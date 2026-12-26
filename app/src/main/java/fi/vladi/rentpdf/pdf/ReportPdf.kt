package fi.vladi.rentpdf.pdf

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.AtomicFile
import fi.vladi.rentpdf.R
import fi.vladi.rentpdf.data.*
import fi.vladi.rentpdf.data.Point
import fi.vladi.rentpdf.media.PhotoStore
import fi.vladi.rentpdf.exchange.LeaseTerms
import fi.vladi.rentpdf.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class PdfOptions(val language:String="system",val second:String="",val paper:String="A4",val photosPerPage:Int=4,val comparison:Boolean=false,val kind:ReportKind=ReportKind.FULL,val profile:PdfProfile=PdfProfile(),val customTitle:String="",val customNotes:String="")
fun PdfOptions.forEntitlement(entitlement:Entitlement,propertyId:String,signed:Boolean=false)=copy(
    second=second.takeIf{entitlement.permits(Feature.BILINGUAL_PDF,propertyId)}.orEmpty(),
    comparison=comparison&&(signed||entitlement.permits(Feature.EXTENDED_COMPARISON,propertyId))
)
fun reportTitle(kind:ReportKind):Int=when(kind){
    ReportKind.FULL->R.string.pdf_act
    ReportKind.CONDITION->R.string.pdf_condition
    ReportKind.INVENTORY->R.string.inventory
    ReportKind.KEYS->R.string.kind_keys
    ReportKind.DAMAGE->R.string.pdf_damage
    ReportKind.CUSTOM->R.string.kind_custom
}
data class PdfParty(val role:String,val name:String,val signedAt:String?,val acknowledged:Boolean,val png:File?)
data class SigningAppendix(val documentId:String,val revision:Int,val hash:String,val parties:List<PdfParty>,val attachments:List<String> = emptyList())
private data class PhotoCell(val photo:Photo?,val title:String,val detail:String="")
object ReportPdf {
    suspend fun generate(context:Context, after:InspectionDetails,before:InspectionDetails?,options:PdfOptions,store:PhotoStore):File=generate(context,after,before,options,store::reportFile,null)
    suspend fun generate(context:Context,after:InspectionDetails,before:InspectionDetails?,options:PdfOptions,photoFile:(Photo)->File,appendix:SigningAppendix?,lease:LeaseTerms?=null):File=withContext(Dispatchers.IO){
        require(lease==null||(appendix!=null&&lease.complete()&&!options.comparison))
        require(!options.comparison || (before!=null && before.inspection.id!=after.inspection.id && before.inspection.propertyId==after.inspection.propertyId))
        require(options.paper in listOf("A4","A3"))
        require(options.photosPerPage in listOf(2,4,6,9,12))
        // Signed portable content must only use its frozen baseline and include the whole document.
        require(appendix==null || ((!options.comparison||after.inspection.baselineId==before?.inspection?.id)&&options.kind==ReportKind.FULL&&options.profile==PdfProfile()&&options.customTitle.isBlank()&&options.customNotes.isBlank()))
        val a=Labels(localizedContext(context,options.language))
        val b=options.second.takeIf{it.isNotBlank()&&it!=options.language}?.let{Labels(localizedContext(context,it))}
        fun label(id:Int,vararg args:Any)=b?.s(id,*args)?.let{second->listOf(a.s(id,*args),second).distinct().joinToString(" / ")}?:a.s(id,*args)
        fun both(value:(Labels)->String)=listOfNotNull(value(a),b?.let(value)).distinct().joinToString(" / ")
        val inspection=after.inspection
        val profile=options.profile.sanitized()
        val logo=profile.logo.takeIf{it.isNotBlank()}?.let{name->
            val file=LogoStore(context).file(name)
            if(file.isFile)BitmapFactory.decodeFile(file.path) else null
        }
        val output=ReportFiles.allocate(File(context.filesDir,"reports"),inspection)
        val document=PdfDocument()
        try {
            val writer=Writer(document,if(options.paper=="A3")842 else 595,if(options.paper=="A3")1191 else 842,profile,logo)
            val chosenKind=if(options.comparison)ReportKind.FULL else options.kind
            val title=if(lease!=null)label(R.string.lease_agreement)else if(options.comparison)label(R.string.comparison)else if(chosenKind==ReportKind.CUSTOM)options.customTitle.trim().take(150).ifBlank{label(reportTitle(chosenKind))}else label(reportTitle(chosenKind))
            writer.title(title)
            writer.heading(inspection.propertyName,17f)
            if(inspection.address.isNotBlank())writer.paragraph(inspection.address,12f)
            writer.divider()
            if(lease!=null){
                val signers=requireNotNull(appendix)
                writer.paragraph("ID: "+signers.documentId+" · "+label(R.string.revision_number,signers.revision),10f)
                writer.section(label(R.string.exchange_participants))
                signers.parties.forEach{p->writer.paragraph(p.role+": "+p.name)}
                writer.section(label(R.string.lease_agreement))
                val first=a.leaseLines(lease);val second=b?.leaseLines(lease)
                first.forEachIndexed{i,(field,value)->
                    writer.heading(listOfNotNull(field,second?.getOrNull(i)?.first).distinct().joinToString(" / "),12f)
                    writer.paragraph(listOfNotNull(value,second?.getOrNull(i)?.second).distinct().joinToString(" / "))
                }
                writer.paragraph(label(R.string.lease_neutral),9f)
            }else{
            fun description(i:Inspection)=both{it.kind(i.kind)}+" · "+both{it.dateOnly(i.observedDate.ifBlank{DateOnly.fromTimestamp(i.createdAt)})}+" · "+label(R.string.revision_number,i.revision)+" · "+label(if(i.completedAt==null)R.string.draft else R.string.completed)
            fun partyFields(i:Inspection):String=listOf(label(R.string.owner) to i.owner,label(R.string.tenant) to i.tenant).filter{it.second.isNotBlank()}.joinToString("\n"){(k,v)->"$k: $v"}
            fun info(i:Inspection)=listOf(description(i),i.propertyName,i.address,partyFields(i),"ID: "+i.id).filter{it.isNotBlank()}.joinToString("\n")
            if(options.comparison){
                val old=requireNotNull(before)
                writer.pair(label(R.string.before),info(old.inspection),label(R.string.after),info(inspection))
                if(old.inspection.completedAt==null||inspection.completedAt==null)writer.paragraph(label(R.string.comparison_draft_note),10f)
                writer.paragraph(label(R.string.comparison_matching_note),9f)
            }else{
                writer.paragraph(description(inspection),11f)
                listOf(label(R.string.owner) to inspection.owner,label(R.string.tenant) to inspection.tenant).filter{it.second.isNotBlank()}.forEach{(key,value)->writer.paragraph("$key: $value")}
                writer.paragraph("ID: "+(appendix?.documentId?:inspection.id),9f)
            }
            if(profile.preparedBy.isNotBlank())writer.paragraph(label(R.string.pdf_prepared_by)+": "+profile.preparedBy)
            if(profile.contact.isNotBlank())writer.paragraph(label(R.string.contact)+": "+profile.contact)
            inspection.revisionOf?.let{writer.paragraph(label(R.string.new_revision)+": "+it,9f)}
            inspection.completedAt?.let{writer.paragraph(label(R.string.completed)+": "+a.date(it),9f)}
            writer.paragraph(label(R.string.neutral_note),9f)
            if(chosenKind==ReportKind.CUSTOM&&options.customNotes.isNotBlank())writer.paragraph(options.customNotes.trim().take(20000),11f)
            val cells=mutableListOf<PhotoCell>()
            var nextPhoto=1
            fun itemText(entry:ItemPhotos?):String {
                val i=entry?.item?:return "—"
                val lines=mutableListOf(both{it.condition(i.condition)})
                listOf(R.string.comment to i.comment,R.string.damage_size to i.damageSize,R.string.repair_cost to i.repairCost,
                    R.string.repair_due to both{it.dateOnly(i.repairDue)},R.string.repair_status to i.repairStatus)
                    .filter{it.second.isNotBlank()}.forEach{(id,value)->lines+=label(id)+": "+value}
                if(i.needsRepair)lines+=label(R.string.repair_needed)
                return lines.joinToString("\n")
            }
            // Evidence metadata remains in the inspection/container, not in presentation captions.
            fun caption(p:Photo)=photoPresentationDetail(p,label(R.string.mark_annotated))
            fun photoReference(number:Int,p:Photo)=numberedPhotoReference(number,label(R.string.photos),caption(p))
            if(options.comparison){
                val old=requireNotNull(before)
                val changes=compare(old,after)
                if(changes.isNotEmpty()){
                    writer.section(label(R.string.before_after))
                    val counts=changes.groupingBy{it.change}.eachCount()
                    writer.paragraph(Change.entries.filter{counts.containsKey(it)}.joinToString("  ·  "){both{l->l.change(it)}+": "+counts.getValue(it)},10f)
                }
                var lastRoom=""
                changes.forEach{r->
                    if(r.room.id!=lastRoom){writer.section(both{it.room(r.room.kind,r.room.name)});lastRoom=r.room.id}
                    val element=both{it.element((r.after?:r.before)!!.item)}
                    writer.heading(element,13f)
                    writer.status(both{it.change(r.change)},when(r.change){Change.NEW_DAMAGE->Color.rgb(168,55,47);Change.RESOLVED->Color.rgb(36,114,82);else->Color.rgb(8,107,115)})
                    val left=r.before?.photos.orEmpty();val right=r.after?.photos.orEmpty()
                    val photoPairs=(0 until maxOf(left.size,right.size)).map{i->Triple(nextPhoto++,left.getOrNull(i),right.getOrNull(i))}
                    fun sideText(item:ItemPhotos?,side:Int)=itemText(item)+photoPairs.mapNotNull{(n,l,r)->(if(side==0)l else r)?.let{"\n"+photoReference(n,it)}}.joinToString("")
                    writer.pair(label(R.string.before),sideText(r.before,0),label(R.string.after),sideText(r.after,1))
                    val name=both{it.room(r.room.kind,r.room.name)}+" · "+element
                    photoPairs.forEach{(number,leftPhoto,rightPhoto)->
                        cells+=PhotoCell(leftPhoto,"$number · "+label(R.string.before)+" · "+name,leftPhoto?.let(::caption).orEmpty())
                        cells+=PhotoCell(rightPhoto,"$number · "+label(R.string.after)+" · "+name,rightPhoto?.let(::caption).orEmpty())
                    }
                }
                val recordPairs=compareRecords(old.records,after.records)
                if(recordPairs.isNotEmpty())writer.section(label(R.string.handover))
                recordPairs.forEach{pair->
                    val r=pair.after?:pair.before?:return@forEach
                    writer.heading(both{it.recordKind(r.category)}+" · "+r.label,12f)
                    if(r.category==RecordKind.INVENTORY.name)writer.status(both{it.change(recordChange(pair.before,pair.after))},Color.rgb(8,107,115))
                    val leftPhotos=pair.before?.let{old.photosFor(it.id)}.orEmpty();val rightPhotos=pair.after?.let{after.photosFor(it.id)}.orEmpty()
                    val photoPairs=(0 until maxOf(leftPhotos.size,rightPhotos.size)).map{i->Triple(nextPhoto++,leftPhotos.getOrNull(i),rightPhotos.getOrNull(i))}
                    fun recordSide(entry:HandoverRecord?,side:Int)= (entry?.let{recordText(a,b,it)}?:"—")+photoPairs.mapNotNull{(n,l,r)->(if(side==0)l else r)?.let{"\n"+photoReference(n,it)}}.joinToString("")
                    writer.pair(label(R.string.before),recordSide(pair.before,0),label(R.string.after),recordSide(pair.after,1))
                    val recordName=both{it.recordKind(r.category)}+" · "+r.label
                    photoPairs.forEach{(n,l,r)->cells+=PhotoCell(l,"$n · "+label(R.string.before)+" · "+recordName,l?.let(::caption).orEmpty());cells+=PhotoCell(r,"$n · "+label(R.string.after)+" · "+recordName,r?.let(::caption).orEmpty())}
                    meterDifference(pair.before,pair.after)?.let{writer.paragraph(label(R.string.reading_difference)+": "+it+" "+r.unit)}
                }
                if(changes.isEmpty()&&recordPairs.isEmpty())writer.paragraph(label(R.string.comparison_empty))
            }else{
                val rooms=reportRooms(after,chosenKind);val records=reportRecords(after,chosenKind)
                rooms.filter{it.items.isNotEmpty()}.forEach{r->
                    val room=both{it.room(r.room.kind,r.room.name)}
                    writer.section(room)
                    r.items.forEach{entry->
                        val element=both{it.element(entry.item)}
                        writer.heading(element,13f)
                        writer.status(both{it.condition(entry.item.condition)},conditionColor(entry.item.condition))
                        writeItemNotes(writer,entry.item,a,b){id,args->label(id,*args)}
                        entry.photos.forEach{p->
                            val n=nextPhoto++
                            writer.paragraph(photoReference(n,p),8.5f)
                            cells+=PhotoCell(p,"$n · $room · $element",caption(p))
                        }
                    }
                }
                RecordKind.entries.forEach{kind->
                    val group=records.filter{it.category==kind.name}
                    if(group.isNotEmpty()){
                        writer.section(both{it.recordKind(kind.name)})
                        group.forEach{r->
                            writer.heading(r.label,12f);val v=recordText(a,b,r);if(v.isNotBlank())writer.paragraph(v)
                            after.photosFor(r.id).forEach{p->
                                val n=nextPhoto++;writer.paragraph(photoReference(n,p),8.5f)
                                cells+=PhotoCell(p,"$n · "+both{it.recordKind(r.category)}+" · "+r.label,caption(p))
                            }
                        }
                    }
                }
                if(rooms.none{it.items.isNotEmpty()}&&records.isEmpty())writer.paragraph(label(R.string.pdf_no_entries))
            }
            if(cells.isNotEmpty()){
                val grid=PhotoGrid.forCount(options.photosPerPage,options.comparison)
                cells.chunked(grid.capacity).forEachIndexed{i,group->
                    writer.photoPage(group,grid,label(R.string.photos)+" · "+(i+1),photoFile)
                }
            }
            val signatureGroups=if(options.comparison)listOf(label(R.string.before) to requireNotNull(before).signatures,label(R.string.after) to after.signatures)else listOf("" to after.signatures)
            if(signatureGroups.any{it.second.isNotEmpty()}){
                writer.startSection()
                if(chosenKind!=ReportKind.FULL)writer.paragraph(label(R.string.pdf_source_signatures),10f)
                signatureGroups.filter{it.second.isNotEmpty()}.forEach{(side,signatures)->
                    writer.section(listOf(label(R.string.signatures),side).filter{it.isNotBlank()}.joinToString(" · "))
                    signatures.forEach{sig->
                        writer.signatureEntry(sig.role+" · "+sig.name+" · "+a.date(sig.signedAt))
                        writer.signature(SignatureCodec.decode(sig.strokes))
                    }
                }
            }
            }
            appendix?.let{aData->
                writer.startSection()
                writer.section(label(R.string.signatures))
                writer.paragraph("ID: "+aData.documentId+" · "+label(R.string.revision_number,aData.revision),10f)
                writer.paragraph(label(R.string.document_checksum)+": "+aData.hash,9f)
                writer.paragraph(label(R.string.exchange_disclaimer),10f)
                if(aData.attachments.isNotEmpty()){
                    writer.heading(label(R.string.documents),13f)
                    aData.attachments.forEach{writer.paragraph(it,9f)}
                }
                aData.parties.forEach{p->
                    writer.signatureEntry(p.role+" · "+p.name)
                    p.signedAt?.let{writer.paragraph(it)}
                    if(p.acknowledged)writer.paragraph(label(R.string.exchange_ack))
                    p.png?.let{writer.signaturePng(it)}
                }
            }
            writer.finish()
            val atomic=AtomicFile(output)
            val stream=atomic.startWrite()
            try {document.writeTo(stream);stream.flush();stream.fd.sync();atomic.finishWrite(stream)}
            catch(t:Throwable){atomic.failWrite(stream);throw t}
            check(output.length()>0)
            output
        } catch(t:Throwable){output.parentFile?.deleteRecursively();throw t}
        finally{document.close();logo?.recycle()}
    }
    private fun conditionColor(condition:String)=when(condition){
        Condition.DAMAGED.name,Condition.BROKEN.name->Color.rgb(168,55,47)
        Condition.FAIR.name,Condition.WORN.name->Color.rgb(144,100,26)
        Condition.NA.name,Condition.UNCHECKED.name->Color.rgb(94,108,115)
        else->Color.rgb(36,114,82)
    }
    private fun recordText(a:Labels,b:Labels?,record:HandoverRecord):String{
        val first=a.recordLines(record);val second=b?.recordLines(record)
        return first.mapIndexed{i,(key,value)->listOfNotNull(key,second?.getOrNull(i)?.first).distinct().joinToString(" / ")+": "+listOfNotNull(value,second?.getOrNull(i)?.second).distinct().joinToString(" / ")}.joinToString("\n")
    }
    private fun writeItemNotes(w:Writer,item:Item,a:Labels,b:Labels?,label:(Int,Array<out Any>)->String){
        listOf(R.string.comment to item.comment,R.string.damage_size to item.damageSize,R.string.repair_cost to item.repairCost,R.string.repair_due to listOfNotNull(a.dateOnly(item.repairDue),b?.dateOnly(item.repairDue)).distinct().joinToString(" / "),R.string.repair_status to item.repairStatus).filter{it.second.isNotBlank()}.forEach{(k,v)->w.paragraph(label(k,emptyArray())+": "+v)}
        if(item.needsRepair)w.paragraph(label(R.string.repair_needed,emptyArray()))
    }

    private class Writer(val doc:PdfDocument,val width:Int,val height:Int,val profile:PdfProfile,val logo:Bitmap?){
        private val margin=34f
        private val content=(width-2*margin).toInt()
        private val teal=Color.rgb(8,107,115)
        private val ink=Color.rgb(38,52,61)
        private val soft=Color.rgb(248,245,239)
        private val rule=Color.rgb(205,218,214)
        private val footerLayout=profile.footer.takeIf{it.isNotBlank()}?.let{layout(it,9f,false,content,ink)}
        private val bottom=height-44f-(footerLayout?.height?.plus(5)?:0)
        private var page:PdfDocument.Page?=null
        private var y=50f
        private var number=0
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val canvas get()=requireNotNull(page).canvas
        private fun newPage(){
            if(page!=null)close()
            page=doc.startPage(PdfDocument.PageInfo.Builder(width,height,++number).create())
            paint.color=teal;canvas.drawRect(0f,0f,width.toFloat(),7f,paint)
            val showLogo=logo!=null&&(number==1||profile.logoAllPages)
            val textWidth=content-(if(showLogo)112 else 0)
            val brand=layout("RentPDF",14f,true,textWidth,teal)
            draw(brand,margin,20f)
            var top=20f+brand.height
            if(profile.header.isNotBlank()){
                val head=layout(profile.header,9f,false,textWidth,ink)
                draw(head,margin,top+3);top+=head.height+3
            }
            if(showLogo){
                val bitmap=requireNotNull(logo)
                val scale=minOf(100f/bitmap.width,42f/bitmap.height)
                val w=bitmap.width*scale;val h=bitmap.height*scale
                canvas.drawBitmap(bitmap,null,RectF(width-margin-w,20f,width-margin,20f+h),paint)
                top=maxOf(top,20f+h)
            }
            y=top+9
            line(y);y+=12
        }
        private fun line(at:Float){paint.color=rule;paint.strokeWidth=.65f;canvas.drawLine(margin,at,width-margin,at,paint)}
        private fun close(){
            line(bottom+8)
            footerLayout?.let{draw(it,margin,bottom+13)}
            paint.color=ink;paint.textSize=8f;paint.typeface=Typeface.DEFAULT
            canvas.drawText("RentPDF · VLADI Mobile Tools & Vision",margin,height-18f,paint)
            val n=number.toString()
            canvas.drawText(n,width-margin-paint.measureText(n),height-18f,paint)
            doc.finishPage(requireNotNull(page));page=null
        }
        fun finish(){if(page!=null)close()}
        private fun ensure(h:Float){if(page==null||y+h>bottom)newPage()}
        private fun layout(value:String,size:Float,bold:Boolean,w:Int=content,color:Int=ink,maxLines:Int=Int.MAX_VALUE):StaticLayout {
            val tp=TextPaint(Paint.ANTI_ALIAS_FLAG).apply{this.color=color;textSize=size;typeface=if(bold)Typeface.DEFAULT_BOLD else Typeface.DEFAULT}
            return StaticLayout.Builder.obtain(value,0,value.length,tp,w.coerceAtLeast(1)).setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).apply{
                if(maxLines!=Int.MAX_VALUE){setMaxLines(maxLines);setEllipsize(TextUtils.TruncateAt.END)}
            }.build()
        }
        private fun draw(value:StaticLayout,x:Float,top:Float){canvas.save();canvas.translate(x,top);value.draw(canvas);canvas.restore()}
        fun divider(){ensure(10f);line(y);y+=10}
        fun title(value:String){paragraph(value,23f,true,teal);y+=4}
        fun section(value:String){
            val l=layout(value,13f,true,content-16,teal)
            if(l.height>220){heading(value,13f);return}
            ensure(l.height+37f)
            paint.color=soft;canvas.drawRect(margin,y,width-margin,y+l.height+12,paint)
            draw(l,margin+8,y+6);y+=l.height+19
        }
        fun heading(text:String,size:Float){ensure(size*2+16);paragraph(text,size,true)}
        fun status(value:String,color:Int){paragraph(value,11f,true,color)}
        fun paragraph(text:String,size:Float=11f,bold:Boolean=false,color:Int=ink){
            var remaining=text.ifBlank{"—"}
            while(remaining.isNotEmpty()){
                ensure(size*2+9)
                val all=layout(remaining,size,bold,color=color)
                var fit=0
                while(fit<all.lineCount && y+all.getLineBottom(fit)<=bottom-5)fit++
                if(fit==0){newPage();continue}
                val end=all.getLineEnd(fit-1).coerceAtLeast(1)
                val fragment=layout(remaining.substring(0,end),size,bold,color=color)
                draw(fragment,margin,y);y+=fragment.height+5
                remaining=remaining.substring(end)
                if(remaining.isNotEmpty())newPage()
            }
        }
        /** Both sides are laid out in aligned columns, with overflow continued on later pages. */
        fun pair(leftTitle:String,left:String,rightTitle:String,right:String){
            val gap=10f;val cellW=(content-gap)/2;val inner=(cellW-14).toInt()
            val leftHead=layout(leftTitle,10f,true,inner,teal)
            val rightHead=layout(rightTitle,10f,true,inner,teal)
            val header=maxOf(leftHead.height,rightHead.height)+10f
            var l=left.ifBlank{"—"};var r=right.ifBlank{"—"}
            while(l.isNotEmpty()||r.isNotEmpty()){
                ensure(header+36)
                val available=bottom-y-header-16
                fun fragment(text:String):Pair<StaticLayout?,Int>{
                    if(text.isEmpty())return null to 0
                    val all=layout(text,10.5f,false,inner)
                    var lines=0
                    while(lines<all.lineCount&&all.getLineBottom(lines)<=available)lines++
                    if(lines==0)return null to 0
                    val end=all.getLineEnd(lines-1).coerceAtLeast(1)
                    return layout(text.substring(0,end),10.5f,false,inner) to end
                }
                val (ll,lc)=fragment(l);val (rr,rc)=fragment(r)
                if(lc==0&&rc==0){newPage();continue}
                val h=header+maxOf(ll?.height?:0,rr?.height?:0)+14
                listOf(Triple(margin,leftHead,ll),Triple(margin+cellW+gap,rightHead,rr)).forEach{(x,head,body)->
                    paint.color=soft;canvas.drawRect(x,y,x+cellW,y+header,paint)
                    paint.color=rule;paint.style=Paint.Style.STROKE;paint.strokeWidth=.6f;canvas.drawRect(x,y,x+cellW,y+h,paint);paint.style=Paint.Style.FILL
                    draw(head,x+7,y+5);body?.let{draw(it,x+7,y+header+6)}
                }
                y+=h+9;l=l.substring(lc);r=r.substring(rc)
                if(l.isNotEmpty()||r.isNotEmpty())newPage()
            }
        }
        fun photoPage(entries:List<PhotoCell>,grid:PhotoGrid,title:String,photoFile:(Photo)->File){
            newPage();section(title)
            val columns=grid.columns;val rows=(entries.size+columns-1)/columns
            val gap=9f;val cellW=(content-gap*(columns-1))/columns;val cellH=(bottom-y-gap*(rows-1))/rows
            entries.forEachIndexed{i,cell->
                val x=margin+(i%columns)*(cellW+gap);val top=y+(i/columns)*(cellH+gap)
                paint.color=soft;canvas.drawRect(x,top,x+cellW,top+cellH,paint)
                val titleLayout=layout(cell.title,10f,true,(cellW-10).toInt(),ink,2)
                val detailLayout=cell.detail.takeIf{it.isNotBlank()}?.let{layout(it,8f,false,(cellW-10).toInt(),ink,3)}
                draw(titleLayout,x+5,top+5)
                val captionEnd=top+8+titleLayout.height
                detailLayout?.let{draw(it,x+5,captionEnd)}
                val imageTop=captionEnd+(detailLayout?.height?:0)+5
                val imageH=(top+cellH-imageTop-5).coerceAtLeast(1f)
                paint.color=Color.WHITE;canvas.drawRect(x+4,imageTop,x+cellW-4,imageTop+imageH,paint)
                if(cell.photo==null){val missing=layout("—",14f,false,(cellW-10).toInt());draw(missing,x+cellW/2-5,imageTop+imageH/2-7)}
                else{
                    // A missing/unreadable evidence photo is an error, not a silently empty report.
                    val bitmap=decodePhoto(photoFile(cell.photo))
                    try{
                        val scale=minOf((cellW-12)/bitmap.width,imageH/bitmap.height)
                        val w=bitmap.width*scale;val h=bitmap.height*scale
                        canvas.drawBitmap(bitmap,null,RectF(x+(cellW-w)/2,imageTop+(imageH-h)/2,x+(cellW+w)/2,imageTop+(imageH+h)/2),paint)
                    }finally{bitmap.recycle()}
                }
                paint.color=rule;paint.style=Paint.Style.STROKE;paint.strokeWidth=.6f;canvas.drawRect(x,top,x+cellW,top+cellH,paint);paint.style=Paint.Style.FILL
            }
            y=bottom
        }
        private fun decodePhoto(f:File):Bitmap{
            val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
            BitmapFactory.decodeFile(f.path,bounds)
            require(bounds.outWidth>0&&bounds.outHeight>0)
            var sample=1
            while(maxOf(bounds.outWidth,bounds.outHeight)/sample>1600)sample*=2
            val image=requireNotNull(BitmapFactory.decodeFile(f.path,BitmapFactory.Options().apply{inSampleSize=sample}))
            if(f.extension!="img")return image
            try{
                val exif=runCatching{androidx.exifinterface.media.ExifInterface(f.path)}.getOrNull()
                val matrix=Matrix().apply{if(exif?.isFlipped==true)postScale(-1f,1f);postRotate((exif?.rotationDegrees?:0).toFloat())}
                val adjusted=Bitmap.createBitmap(image,0,0,image.width,image.height,matrix,true)
                if(adjusted!==image)image.recycle()
                return adjusted
            }catch(t:Throwable){image.recycle();throw t}
        }
        fun startSection(){newPage()}
        fun signatureEntry(value:String){ensure(150f);heading(value,12f)}
        fun signaturePng(file:File){
            ensure(110f)
            val image=requireNotNull(BitmapFactory.decodeFile(file.path))
            try{
                val scale=minOf(260f/image.width,90f/image.height)
                canvas.drawBitmap(image,null,RectF(margin,y,margin+image.width*scale,y+image.height*scale),paint)
                y+=image.height*scale+12
            }finally{image.recycle()}
        }
        fun signature(strokes:List<List<Point>>){
            ensure(95f);paint.color=ink;paint.strokeWidth=1.6f;paint.strokeCap=Paint.Cap.ROUND
            strokes.forEach{stroke->stroke.zipWithNext().forEach{(a,b)->canvas.drawLine(margin+a.x*240,y+a.y*75,margin+b.x*240,y+b.y*75,paint)}}
            y+=85
        }
    }
}
