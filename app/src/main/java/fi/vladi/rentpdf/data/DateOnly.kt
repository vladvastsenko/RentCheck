package fi.vladi.rentpdf.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.ResolverStyle
import java.util.Locale

/** Date-only user inputs are ISO-8601 strings, never local-midnight timestamps. */
object DateOnly {
    val years=1900..2100
    private val legacyDot=DateTimeFormatter.ofPattern("d.M.uuuu",Locale.ROOT).withResolverStyle(ResolverStyle.STRICT)
    fun parse(value:String):LocalDate?=runCatching{LocalDate.parse(value)}.getOrNull()?.takeIf{it.year in years}
    fun legacy(value:String):LocalDate?=parse(value)?:runCatching{LocalDate.parse(value,legacyDot)}.getOrNull()?.takeIf{it.year in years}
    fun valid(value:String)=parse(value)?.toString()==value
    fun today()=LocalDate.now().coerceIn(LocalDate.of(years.first,1,1),LocalDate.of(years.last,12,31))
    fun fromTimestamp(value:Long)=Instant.ofEpochMilli(value).atZone(ZoneId.systemDefault()).toLocalDate().toString()
    fun display(value:String,locale:Locale):String=legacy(value)?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))?:value
    fun toPickerMillis(date:LocalDate)=date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    fun fromPickerMillis(value:Long)=Instant.ofEpochMilli(value).atZone(ZoneOffset.UTC).toLocalDate().toString()
}
