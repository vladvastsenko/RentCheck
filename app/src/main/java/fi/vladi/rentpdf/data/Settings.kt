package fi.vladi.rentpdf.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map
private val Context.settingsStore by preferencesDataStore("settings")
data class Settings(val name:String="",val theme:String="system",val language:String="system",val pdfLanguage:String="system",val pdfSecondLanguage:String="",val activePropertyId:String?=null,val remindersEnabled:Boolean=false,val pdfProfile:PdfProfile=PdfProfile())
class SettingsRepository(private val context:Context) {
    private val name=stringPreferencesKey("name")
    private val theme=stringPreferencesKey("theme")
    private val language=stringPreferencesKey("language")
    private val pdfLanguage=stringPreferencesKey("pdf_language")
    private val pdfSecond=stringPreferencesKey("pdf_second_language")
    private val activeProperty=stringPreferencesKey("active_property_id")
    private val reminders=booleanPreferencesKey("reminders_enabled")
    private val pdfPreparedBy=stringPreferencesKey("pdf_prepared_by")
    private val pdfContact=stringPreferencesKey("pdf_contact")
    private val pdfHeader=stringPreferencesKey("pdf_header")
    private val pdfFooter=stringPreferencesKey("pdf_footer")
    private val pdfLogo=stringPreferencesKey("pdf_logo")
    private val pdfLogoAll=booleanPreferencesKey("pdf_logo_all")
    private val pdfPaper=stringPreferencesKey("pdf_paper")
    private val pdfPhotos=intPreferencesKey("pdf_photos")
    // A SAF grant belongs to this Android installation; never put the URI in portable backups.
    private val backupFolderKey=stringPreferencesKey("backup_folder_uri")
    val backupFolder=context.settingsStore.data.map{it[backupFolderKey]}
    suspend fun setBackupFolder(uri:String?){context.settingsStore.edit{if(uri==null)it.remove(backupFolderKey)else it[backupFolderKey]=uri}}

    val values=context.settingsStore.data.map { Settings(it[name].orEmpty(),it[theme]?:"system",it[language]?:"system",it[pdfLanguage]?:"system",it[pdfSecond].orEmpty(),it[activeProperty],it[reminders]?:false,PdfProfile(it[pdfPreparedBy].orEmpty(),it[pdfContact].orEmpty(),it[pdfHeader].orEmpty(),it[pdfFooter].orEmpty(),it[pdfLogo].orEmpty(),it[pdfLogoAll]?:false,it[pdfPaper]?:"A4",it[pdfPhotos]?:4).sanitized()) }
    suspend fun savePdfProfile(value:PdfProfile){
        val v=value.sanitized()
        context.settingsStore.edit{it[pdfPreparedBy]=v.preparedBy;it[pdfContact]=v.contact;it[pdfHeader]=v.header;it[pdfFooter]=v.footer;it[pdfLogo]=v.logo;it[pdfLogoAll]=v.logoAllPages;it[pdfPaper]=v.paper;it[pdfPhotos]=v.photosPerPage}
    }
    suspend fun restorePresentation(value:fi.vladi.rentpdf.backup.BackupPresentation){
        val v=value.sanitized();val p=v.profile
        context.settingsStore.edit{it[name]=v.name;it[theme]=v.theme;it[language]=v.language;it[pdfLanguage]=v.pdfLanguage;it[pdfSecond]=v.pdfSecondLanguage
            it[pdfPreparedBy]=p.preparedBy;it[pdfContact]=p.contact;it[pdfHeader]=p.header;it[pdfFooter]=p.footer;it[pdfLogo]=p.logo;it[pdfLogoAll]=p.logoAllPages;it[pdfPaper]=p.paper;it[pdfPhotos]=p.photosPerPage}
    }
    suspend fun setReminders(enabled:Boolean){ context.settingsStore.edit { it[reminders]=enabled } }
    suspend fun initializeActiveProperty(id:String) { context.settingsStore.edit { if(it[activeProperty]==null)it[activeProperty]=id } }
    suspend fun setActiveProperty(id:String) { context.settingsStore.edit { it[activeProperty]=id } }
    suspend fun save(value:Settings) { context.settingsStore.edit { it[name]=value.name;it[theme]=value.theme;it[language]=value.language;it[pdfLanguage]=value.pdfLanguage;it[pdfSecond]=value.pdfSecondLanguage } }
}
