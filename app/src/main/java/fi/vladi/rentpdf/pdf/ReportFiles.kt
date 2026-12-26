package fi.vladi.rentpdf.pdf

import fi.vladi.rentpdf.data.DateOnly
import fi.vladi.rentpdf.data.Inspection
import fi.vladi.rentpdf.data.newId
import java.io.File
import fi.vladi.rentpdf.exchange.Canonical
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Names are user-facing, and independent from internal document IDs and hashes. */
object ReportFiles {
    private fun safe(value: String): String = value
        .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+"), "_")
        .replace(Regex("\\s+"), " ")
        .trim(' ', '.', '_')
        .take(70)
        .let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }
        .trimEnd(' ', '.', '_')

    fun name(inspection: Inspection): String {
        val address = safe(inspection.address).ifBlank { safe(inspection.propertyName) }.ifBlank { "Property" }
        val date = DateOnly.legacy(inspection.observedDate)?.toString() ?: DateOnly.fromTimestamp(inspection.createdAt)
        return "RentPDF_${address}_${date}.pdf"
    }

    /** Separate immutable exports, even when two inspections have the same address/date. */
    fun allocate(root: File, inspection: Inspection): File {
        check(root.isDirectory || root.mkdirs())
        val folder = File(root, newId())
        check(folder.mkdir())
        File(folder,"property.id").writeText(inspection.propertyId)
        return File(folder, name(inspection))
    }

    fun propertyId(report:File):String?=runCatching{
        val meta=File(report.parentFile,"property.id")
        if(meta.isFile&&meta.length() in 1..128)meta.readText() else null
    }.getOrNull()

    /** Both the new layout and PDFs created by older versions remain visible. */
    fun list(root: File): List<File> = root.walkTopDown().maxDepth(2)
        .filter { it.isFile && it.extension.equals("pdf", ignoreCase = true) }
        .sortedByDescending { it.lastModified() }.toList()

    fun copyReceived(root: File, inspection: Inspection, source: File): File {
        // A validated portable report uses its SHA-256 as its internal ZIP filename.
        require(source.name.matches(Regex("[0-9a-f]{64}\\.pdf")))
        val digest=source.nameWithoutExtension
        require(source.isFile&&Canonical.hash(source)==digest){"Received report checksum mismatch"}
        val folder = File(root, "received-" + digest)
        check(folder.isDirectory || folder.mkdirs())
        val output = File(folder, name(inspection))
        if(!File(folder,"property.id").exists())File(folder,"property.id").writeText(inspection.propertyId)
        if (output.isFile && output.length() == source.length() && Canonical.hash(output)==digest) return output
        val temp = File.createTempFile("report-", ".tmp", folder)
        try {
            source.copyTo(temp, overwrite = true)
            require(Canonical.hash(temp)==digest)
            java.io.RandomAccessFile(temp,"rw").use{it.fd.sync()}
            Files.move(temp.toPath(),output.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            return output
        } finally { temp.delete() }
    }
}
