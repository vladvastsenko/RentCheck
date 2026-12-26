package fi.vladi.rentpdf.data

/** Presentation preferences only; never part of a portable signed document. */
data class PdfProfile(
    val preparedBy:String="",
    val contact:String="",
    val header:String="",
    val footer:String="",
    val logo:String="",
    val logoAllPages:Boolean=false,
    val paper:String="A4",
    val photosPerPage:Int=4
){
    fun sanitized()=copy(preparedBy=preparedBy.trim().take(120),contact=contact.trim().take(200),
        header=header.trim().replace(Regex("\\s+")," ").take(180),footer=footer.trim().replace(Regex("\\s+")," ").take(180),
        logo=logo.takeIf{it.matches(Regex("[0-9a-f-]{36}\\.png"))}.orEmpty(),
        paper=paper.takeIf{it in listOf("A4","A3")}?:"A4",
        photosPerPage=photosPerPage.takeIf{it in listOf(2,4,6,9,12)}?:4)
}
