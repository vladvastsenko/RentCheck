package fi.vladi.rentpdf.exchange
import android.content.Context
import fi.vladi.rentpdf.pdf.*
import fi.vladi.rentpdf.ui.Labels
import fi.vladi.rentpdf.ui.localizedContext
import fi.vladi.rentpdf.ui.partyRole
import java.io.File

suspend fun finalPdf(context:Context,s:PortableSession,options:PdfOptions):File {
    check(s.allSigned&&s.status!=DocumentStatus.ANNULLED)
    Container.validate(s)
    val l=Labels(localizedContext(context,options.language))
    val appendix=SigningAppendix(s.id,s.revision,s.hash,s.parties.map{p->
        val decision=requireNotNull(s.decision(p.id("id")))
        PdfParty(listOfNotNull(l.partyRole(p),options.second.takeIf{it.isNotBlank()}?.let{Labels(localizedContext(context,it)).partyRole(p)}).distinct().joinToString(" / "),p.text("name"),decision.text("at"),decision.getBoolean("acknowledged"),s.file(decision.text("path")))
    },s.document.getJSONArray("attachments").objects().map{a->a.optString("name",a.text("path"))})
    val current=s.current
    val locked=current.copy(inspection=current.inspection.copy(completedAt=s.signed.maxOf{java.time.Instant.parse(it.text("at")).toEpochMilli()}))
    val f=ReportPdf.generate(context,locked,s.baseline,options.copy(comparison=s.baseline!=null,kind=ReportKind.FULL,profile=fi.vladi.rentpdf.data.PdfProfile(),customTitle="",customNotes=""),{p->s.file(p.annotation?:p.original)},appendix,s.lease)
    val dest=s.file("reports/"+Canonical.hash(f)+".pdf");dest.parentFile!!.mkdirs();if(!dest.exists())f.copyTo(dest)
    return f
}
