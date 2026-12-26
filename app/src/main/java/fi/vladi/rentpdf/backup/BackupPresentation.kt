package fi.vladi.rentpdf.backup

import fi.vladi.rentpdf.data.PdfProfile
import fi.vladi.rentpdf.data.Settings
import fi.vladi.rentpdf.ui.supportedLanguages
import org.json.JSONObject

/** Cross-platform display preferences only. Security, permissions, purchase
 * state, active property and device-specific paths are never serialized. */
data class BackupPresentation(
    val name:String,val theme:String,val language:String,val pdfLanguage:String,val pdfSecondLanguage:String,val profile:PdfProfile
){
    fun sanitized()=copy(name=name.trim().take(120),theme=theme.takeIf{it in listOf("light","dark","system")}?: "system",
        language=language.takeIf{it=="system"||it in supportedLanguages}?: "system",
        pdfLanguage=pdfLanguage.takeIf{it=="system"||it in supportedLanguages}?: "system",
        pdfSecondLanguage=pdfSecondLanguage.takeIf{it in supportedLanguages}.orEmpty(),profile=profile.sanitized())
    fun json():JSONObject=JSONObject().put("name",name).put("theme",theme).put("language",language)
        .put("pdfLanguage",pdfLanguage).put("pdfSecondLanguage",pdfSecondLanguage)
        .put("profile",JSONObject().put("preparedBy",profile.preparedBy).put("contact",profile.contact)
            .put("header",profile.header).put("footer",profile.footer).put("logo",profile.logo)
            .put("logoAllPages",profile.logoAllPages).put("paper",profile.paper).put("photosPerPage",profile.photosPerPage))
    companion object{
        fun from(settings:Settings)=BackupPresentation(settings.name,settings.theme,settings.language,settings.pdfLanguage,settings.pdfSecondLanguage,settings.pdfProfile).sanitized()
        fun parse(j:JSONObject):BackupPresentation{
            require(j.keys().asSequence().toSet()==setOf("name","theme","language","pdfLanguage","pdfSecondLanguage","profile"))
            val p=j.getJSONObject("profile")
            require(p.keys().asSequence().toSet()==setOf("preparedBy","contact","header","footer","logo","logoAllPages","paper","photosPerPage"))
            fun str(obj:JSONObject,key:String)=obj.get(key) as? String?:error("Invalid setting")
            val photos=p.get("photosPerPage") as? Number?:error("Invalid photo density")
            require(photos.toDouble()==photos.toInt().toDouble())
            val value=BackupPresentation(str(j,"name"),str(j,"theme"),str(j,"language"),str(j,"pdfLanguage"),str(j,"pdfSecondLanguage"),
                PdfProfile(str(p,"preparedBy"),str(p,"contact"),str(p,"header"),str(p,"footer"),str(p,"logo"),p.get("logoAllPages") as Boolean,str(p,"paper"),photos.toInt()))
            require(value==value.sanitized())
            return value
        }
    }
}
