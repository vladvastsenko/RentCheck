package fi.vladi.rentpdf.exchange

import fi.vladi.rentpdf.data.DateOnly
import fi.vladi.rentpdf.data.Property
import org.json.JSONObject

/** User-authored agreement, no jurisdiction-specific clauses or legal conclusions. */
data class LeaseTerms(
    val propertyType:String="",val area:String="",val ownerContact:String="",val tenantContact:String="",
    val start:String="",val end:String="",val rent:String="",val currency:String="EUR",val deposit:String="",
    val payment:String="",val utilities:String="",val termination:String="",val terms:String=""
){
    fun valid():Boolean =
        listOf(propertyType,area,ownerContact,tenantContact).all{it.length<=1000} &&
        (start.isEmpty()||DateOnly.valid(start))&&(end.isEmpty()||DateOnly.valid(end))&&
        (start.isEmpty()||end.isEmpty()||start<=end)&&
        listOf(rent,deposit).all{it.isEmpty()||it.matches(Regex("[0-9]{1,16}(\\.[0-9]{1,8})?"))} &&
        currency.matches(Regex("[A-Z]{3}"))&&
        listOf(payment,utilities,termination,terms).all{it.length<=20000}
    fun complete():Boolean=valid()&&start.isNotBlank()&&rent.isNotBlank()
    fun json():JSONObject=obj("propertyType" to propertyType,"area" to area,"ownerContact" to ownerContact,"tenantContact" to tenantContact,
        "start" to start,"end" to end,"rent" to rent,"currency" to currency,"deposit" to deposit,"payment" to payment,
        "utilities" to utilities,"termination" to termination,"terms" to terms)
    companion object{
        fun from(p:Property)=LeaseTerms(propertyType=p.type.take(1000),area=p.area.take(1000),
            start=DateOnly.legacy(p.leaseStart)?.toString().orEmpty(),end=DateOnly.legacy(p.leaseEnd)?.toString().orEmpty(),
            currency=p.currency.takeIf{it.matches(Regex("[A-Z]{3}"))}?:"EUR",
            deposit=p.deposit.trim().replace(',','.').takeIf{it.matches(Regex("[0-9]{1,16}(\\.[0-9]{1,8})?"))}.orEmpty())
        fun decode(j:JSONObject):LeaseTerms{
            require(j.keys().asSequence().toSet()==LeaseTerms().json().keys().asSequence().toSet())
            require(j.keys().asSequence().all{j.get(it) is String})
            return LeaseTerms(j.text("propertyType"),j.text("area"),j.text("ownerContact"),j.text("tenantContact"),j.text("start"),j.text("end"),j.text("rent"),
                j.text("currency"),j.text("deposit"),j.text("payment"),j.text("utilities"),j.text("termination"),j.text("terms")).also{require(it.valid())}
        }
    }
}
