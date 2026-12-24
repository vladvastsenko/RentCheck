package fi.vladi.rentpdf.exchange
import android.content.Context
import fi.vladi.rentpdf.pdf.*
import fi.vladi.rentpdf.ui.Labels
import fi.vladi.rentpdf.ui.localizedContext
import java.io.File

suspend fun finalPdf(context:Context,s:PortableSession,options:PdfOptions):File {
    check(s.status==DocumentStatus.SIGNED)
    Container.validate(s)
    val l=Labels(localizedContext(context,options.language))
    val appendix=SigningAppendix(s.id,s.revision,s.hash,s.parties.map{p->
        val decision=requireNotNull(s.decision(p.id("id")))
        PdfParty(l.partyRole(p),p.text("name"),decision.text("at"),decision.getBoolean("acknowledged"),s.file(decision.text("path")))
    })
    val current=s.current
    val locked=current.copy(inspection=current.inspection.copy(completedAt=java.time.Instant.parse(s.signed.maxOf{it.text("at")}).toEpochMilli()))
    val f=ReportPdf.generate(context,locked,s.baseline,options.copy(comparison=s.baseline!=null),{p->s.file(p.original)},appendix)
    val dest=s.file("reports/"+Canonical.hash(f)+".pdf");dest.parentFile!!.mkdirs();if(!dest.exists())f.copyTo(dest)
    return f
}
