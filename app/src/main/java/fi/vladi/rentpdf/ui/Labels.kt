package fi.vladi.rentpdf.ui

import android.content.Context
import android.content.res.Configuration
import java.util.Locale
import fi.vladi.rentpdf.R
import fi.vladi.rentpdf.data.*

val supportedLanguages=listOf("en","fi","ru","et","sv","nb","da","it","fr","es","de","pl","lt","lv","nl","pt","cs","sk","hu","ro","bg","hr","sl","el","uk")
fun localizedContext(context:Context,language:String):Context {
    val requested=(if(language=="system")context.resources.configuration.locales[0].language else language).let{if(it=="no")"nb" else it}
    val resolved=requested.takeIf{it in supportedLanguages}?:"en"
    return context.createConfigurationContext(Configuration(context.resources.configuration).apply{setLocale(Locale.forLanguageTag(resolved))})
}
class Labels(val context:Context) {
    fun s(id:Int,vararg args:Any):String=if(args.isEmpty())context.getString(id)else context.getString(id,*args)
    private fun code(prefix:String,value:String):String {
        val id=when(prefix+value.lowercase(Locale.ROOT)) {
            "kind_move_in" -> R.string.kind_move_in
            "kind_move_out" -> R.string.kind_move_out
            "kind_periodic" -> R.string.kind_periodic
            "kind_after_renovation" -> R.string.kind_after_renovation
            "kind_keys" -> R.string.kind_keys
            "kind_custom" -> R.string.kind_custom
            "condition_new" -> R.string.condition_new
            "condition_excellent" -> R.string.condition_excellent
            "condition_good" -> R.string.condition_good
            "condition_fair" -> R.string.condition_fair
            "condition_worn" -> R.string.condition_worn
            "condition_damaged" -> R.string.condition_damaged
            "condition_broken" -> R.string.condition_broken
            "condition_unchecked" -> R.string.condition_unchecked
            "condition_na" -> R.string.condition_na
            "room_entry" -> R.string.room_entry
            "room_kitchen" -> R.string.room_kitchen
            "room_living" -> R.string.room_living
            "room_bedroom" -> R.string.room_bedroom
            "room_bath" -> R.string.room_bath
            "room_wc" -> R.string.room_wc
            "room_balcony" -> R.string.room_balcony
            "room_terrace" -> R.string.room_terrace
            "room_storage" -> R.string.room_storage
            "room_garage" -> R.string.room_garage
            "room_basement" -> R.string.room_basement
            "room_other" -> R.string.room_other
            "element_floor" -> R.string.element_floor
            "element_walls" -> R.string.element_walls
            "element_ceiling" -> R.string.element_ceiling
            "element_doors" -> R.string.element_doors
            "element_windows" -> R.string.element_windows
            "element_lighting" -> R.string.element_lighting
            "element_electrical" -> R.string.element_electrical
            "element_heating" -> R.string.element_heating
            "element_ventilation" -> R.string.element_ventilation
            "element_plumbing" -> R.string.element_plumbing
            "element_furniture" -> R.string.element_furniture
            "element_appliances" -> R.string.element_appliances
            "element_cleanliness" -> R.string.element_cleanliness
            "element_other" -> R.string.element_other
            "change_new_damage" -> R.string.change_new_damage
            "change_existing_damage" -> R.string.change_existing_damage
            "change_resolved" -> R.string.change_resolved
            "change_changed" -> R.string.change_changed
            "change_same" -> R.string.change_same
            "change_not_comparable" -> R.string.change_not_comparable
            "change_added" -> R.string.change_added
            "change_removed" -> R.string.change_removed
            else -> 0
        }
        return if(id!=0)context.getString(id) else value
    }
    fun date(time:Long)=java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM,java.text.DateFormat.SHORT,context.resources.configuration.locales[0]).format(java.util.Date(time))
    fun kind(value:String)=code("kind_",value)
    fun condition(value:String)=code("condition_",value)
    fun change(value:Change)=code("change_",value.name)
    fun room(kind:String,name:String)=name.ifBlank{code("room_",kind)}
    fun element(item:Item)=item.name.ifBlank{code("element_",item.kind)}
}
