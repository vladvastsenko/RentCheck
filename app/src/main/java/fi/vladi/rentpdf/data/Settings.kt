package fi.vladi.rentpdf.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map
private val Context.settingsStore by preferencesDataStore("settings")
data class Settings(val name:String="",val theme:String="system",val language:String="system",val pdfLanguage:String="system",val pdfSecondLanguage:String="",val activePropertyId:String?=null,val remindersEnabled:Boolean=false)
class SettingsRepository(private val context:Context) {
    private val name=stringPreferencesKey("name")
    private val theme=stringPreferencesKey("theme")
    private val language=stringPreferencesKey("language")
    private val pdfLanguage=stringPreferencesKey("pdf_language")
    private val pdfSecond=stringPreferencesKey("pdf_second_language")
    private val activeProperty=stringPreferencesKey("active_property_id")
    private val reminders=booleanPreferencesKey("reminders_enabled")
    val values=context.settingsStore.data.map { Settings(it[name].orEmpty(),it[theme]?:"system",it[language]?:"system",it[pdfLanguage]?:"system",it[pdfSecond].orEmpty(),it[activeProperty],it[reminders]?:false) }
    suspend fun setReminders(enabled:Boolean){ context.settingsStore.edit { it[reminders]=enabled } }
    suspend fun initializeActiveProperty(id:String) { context.settingsStore.edit { if(it[activeProperty]==null)it[activeProperty]=id } }
    suspend fun setActiveProperty(id:String) { context.settingsStore.edit { it[activeProperty]=id } }
    suspend fun save(value:Settings) { context.settingsStore.edit { it[name]=value.name;it[theme]=value.theme;it[language]=value.language;it[pdfLanguage]=value.pdfLanguage;it[pdfSecond]=value.pdfSecondLanguage } }
}
