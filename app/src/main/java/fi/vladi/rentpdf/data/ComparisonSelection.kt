package fi.vladi.rentpdf.data

/** Stable, date-ordered choices for both linked and independent inspections.
 * Drafts are deliberately included and must be visibly labelled by the caller. */
fun comparisonChoices(inspections:List<Inspection>,propertyId:String):List<Inspection> =
    inspections.filter{it.propertyId==propertyId}.sortedWith(
        compareByDescending<Inspection>{DateOnly.legacy(it.observedDate)?.toString()?:DateOnly.fromTimestamp(it.createdAt)}
            .thenByDescending{it.createdAt}.thenByDescending{it.revision}.thenBy{it.id}
    )
fun defaultComparisonAfter(choices:List<Inspection>):Inspection? =
    choices.firstOrNull{it.kind==CheckKind.MOVE_OUT.name}?:choices.firstOrNull()

fun defaultComparisonBefore(choices:List<Inspection>,after:Inspection):Inspection? {
    val remaining=choices.filter{it.id!=after.id&&it.propertyId==after.propertyId}
    val earlier=remaining.filter{candidate->
        val a=DateOnly.legacy(after.observedDate)?.toString()?:DateOnly.fromTimestamp(after.createdAt)
        val b=DateOnly.legacy(candidate.observedDate)?.toString()?:DateOnly.fromTimestamp(candidate.createdAt)
        b<a||(b==a&&candidate.createdAt<=after.createdAt)
    }
    return remaining.firstOrNull{it.id==after.baselineId}
        ?:earlier.firstOrNull{it.kind==CheckKind.MOVE_IN.name}
        ?:earlier.firstOrNull()
        ?:remaining.firstOrNull{it.kind==CheckKind.MOVE_IN.name}
        ?:remaining.firstOrNull()
}
