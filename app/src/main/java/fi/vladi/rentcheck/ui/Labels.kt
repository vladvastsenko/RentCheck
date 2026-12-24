package fi.vladi.rentcheck.ui

import android.content.Context
import android.content.res.Configuration
import java.util.Locale
import fi.vladi.rentcheck.R
import fi.vladi.rentcheck.data.*

fun localizedContext(context:Context,language:String):Context {
    if(language=="system") return context
    return context.createConfigurationContext(Configuration(context.resources.configuration).apply{setLocale(Locale.forLanguageTag(language))})
}
class Labels(val context:Context) {
    fun s(id:Int,vararg args:Any):String=if(args.isEmpty())context.getString(id)else context.getString(id,*args)
    private fun code(prefix:String,value:String):String {
        val id=context.resources.getIdentifier(prefix+value.lowercase(Locale.ROOT),"string",context.packageName)
        return if(id!=0)context.getString(id) else value
    }
    fun kind(value:String)=code("kind_",value)
    fun condition(value:String)=code("condition_",value)
    fun change(value:Change)=code("change_",value.name)
    fun room(kind:String,name:String)=name.ifBlank{code("room_",kind)}
    fun element(item:Item)=item.name.ifBlank{code("element_",item.kind)}
}
