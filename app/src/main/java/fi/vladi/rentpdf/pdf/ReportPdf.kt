package fi.vladi.rentpdf.pdf

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.AtomicFile
import fi.vladi.rentpdf.R
import fi.vladi.rentpdf.data.*
import fi.vladi.rentpdf.data.Point
import fi.vladi.rentpdf.media.PhotoStore
import fi.vladi.rentpdf.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class PdfOptions(val language:String="system",val second:String="",val paper:String="A4",val photosPerPage:Int=4,val comparison:Boolean=false)
/** Signed documents are never restricted to a partial rendering. Only optional bilingual
 * output is subject to the creator's current plan. Previously received PDFs remain readable. */
fun PdfOptions.forEntitlement(entitlement:Entitlement,propertyId:String,signed:Boolean=false)=copy(
    second=second.takeIf{entitlement.permits(Feature.BILINGUAL_PDF,propertyId)}.orEmpty(),
    comparison=comparison&&(signed||entitlement.permits(Feature.EXTENDED_COMPARISON,propertyId))
)
data class PdfParty(val role:String,val name:String,val signedAt:String?,val acknowledged:Boolean,val png:File?)
data class SigningAppendix(val documentId:String,val revision:Int,val hash:String,val parties:List<PdfParty>,val attachments:List<String> = emptyList())
object ReportPdf {
    suspend fun generate(context:Context, after:InspectionDetails,before:InspectionDetails?,options:PdfOptions,store:PhotoStore):File=generate(context,after,before,options,{p->store.file(p.displayFile)},null)
    suspend fun generate(context:Context,after:InspectionDetails,before:InspectionDetails?,options:PdfOptions,photoFile:(Photo)->File,appendix:SigningAppendix?):File=withContext(Dispatchers.IO){
        require(!options.comparison || (before!=null && before.inspection.id!=after.inspection.id && before.inspection.propertyId==after.inspection.propertyId))
        // Signed portable content must only use its frozen baseline, never a manually selected one.
        require(appendix==null || !options.comparison || after.inspection.baselineId==before?.inspection?.id)
        require(options.photosPerPage in listOf(2,4,6,9,12))
        val a=Labels(localizedContext(context,options.language))
        val b=options.second.takeIf{it.isNotBlank()&&it!=options.language}?.let{Labels(localizedContext(context,it))}
        fun label(id:Int,vararg args:Any)=b?.s(id,*args)?.let{second->listOf(a.s(id,*args),second).distinct().joinToString(" / ")}?:a.s(id,*args)
        fun both(value:(Labels)->String)=listOfNotNull(value(a),b?.let(value)).distinct().joinToString(" / ")
        val inspection=after.inspection
        val output=ReportFiles.allocate(File(context.filesDir,"reports"),inspection)
        val document=PdfDocument()
        try {
            val writer=Writer(document,if(options.paper=="A3")842 else 595,if(options.paper=="A3")1191 else 842)
            writer.heading(label(if(options.comparison)R.string.comparison else R.string.pdf_report),20f)
            writer.paragraph("RentPDF — Property Inspection & Handover",12f)
            writer.heading(inspection.propertyName,16f)
            listOf(label(R.string.address) to inspection.address,label(R.string.owner) to inspection.owner,label(R.string.tenant) to inspection.tenant).filter{it.second.isNotBlank()}.forEach{(key,value)->writer.paragraph("$key: $value")}
            writer.paragraph(both{it.kind(inspection.kind)}+" · "+a.date(inspection.createdAt))
            if(inspection.observedDate.isNotBlank())writer.paragraph(label(R.string.inspection_date)+": "+both{it.dateOnly(inspection.observedDate)})
            writer.paragraph(label(R.string.revision_number,inspection.revision)+" · "+label(if(inspection.completedAt==null)R.string.draft else R.string.completed))
            inspection.revisionOf?.let{writer.paragraph(label(R.string.new_revision)+": "+it)}
            inspection.completedAt?.let{writer.paragraph(label(R.string.completed)+": "+a.date(it))}
            writer.paragraph("ID: "+(appendix?.documentId?:inspection.id),9f)
            writer.paragraph(label(R.string.neutral_note),10f)
            if(options.comparison){
                val old=requireNotNull(before)
                writer.paragraph(label(R.string.before)+": "+both{it.kind(old.inspection.kind)}+" · "+both{it.dateOnly(old.inspection.observedDate.ifBlank{DateOnly.fromTimestamp(old.inspection.createdAt)})}+" · "+label(R.string.revision_number,old.inspection.revision)+" · "+label(if(old.inspection.completedAt==null)R.string.draft else R.string.completed))
                writer.paragraph("ID: "+old.inspection.id,9f)
                writer.paragraph(label(R.string.after)+": "+both{it.kind(inspection.kind)}+" · "+both{it.dateOnly(inspection.observedDate.ifBlank{DateOnly.fromTimestamp(inspection.createdAt)})}+" · "+label(R.string.revision_number,inspection.revision)+" · "+label(if(inspection.completedAt==null)R.string.draft else R.string.completed))
                if(old.inspection.completedAt==null||inspection.completedAt==null)writer.paragraph(label(R.string.comparison_draft_note),10f)
                writer.paragraph(label(R.string.comparison_matching_note),9f)
                compare(old,after).forEach{r->
                    writer.heading(both{it.room(r.room.kind,r.room.name)}+" · "+both{it.element((r.after?:r.before)!!.item)},13f)
                    writer.paragraph(both{it.change(r.change)},12f)
                    listOf(label(R.string.before) to r.before,label(R.string.after) to r.after).forEach{(side,entry)->
                        writer.paragraph(side+": "+(entry?.let{both{l->l.condition(it.item.condition)}}?:"—"))
                        entry?.let{writeItemNotes(writer,it.item,a,b){id,args->label(id,*args)}}
                    }
                    val left=r.before?.photos.orEmpty();val right=r.after?.photos.orEmpty()
                    if(left.isNotEmpty()||right.isNotEmpty()){
                        if((left+right).any{it.annotation!=null})writer.paragraph("* "+label(R.string.mark_annotated)+" · "+label(R.string.mark_original_notice),9f)
                        listOf(label(R.string.before) to left,label(R.string.after) to right).forEach{(side,photos)->photos.forEachIndexed{i,p->writer.paragraph("$side ${i+1}: "+photoCaption(a,b,p),8f)}}
                        (0 until maxOf(left.size,right.size)).chunked((options.photosPerPage/2).coerceAtLeast(1)).forEach{indices->
                            writer.photoPage(indices.flatMap{i->listOf(left.getOrNull(i) to (label(R.string.before)+" ${i+1}"+if(left.getOrNull(i)?.annotation!=null)" *" else ""),right.getOrNull(i) to (label(R.string.after)+" ${i+1}"+if(right.getOrNull(i)?.annotation!=null)" *" else ""))},2,options.photosPerPage/2,photoFile)
                        }
                    }
                }
                writer.heading(label(R.string.handover),15f)
                compareRecords(old.records,after.records).forEach{pair->
                    val r=pair.after?:pair.before?:return@forEach
                    writer.heading(both{it.recordKind(r.category)}+" · "+r.label,12f)
                    listOf(label(R.string.before) to pair.before,label(R.string.after) to pair.after).forEach{(side,entry)->
                        writer.paragraph(side)
                        if(entry==null)writer.paragraph("—")else writer.paragraph(recordText(a,b,entry))
                    }
                    meterDifference(pair.before,pair.after)?.let{writer.paragraph(label(R.string.reading_difference)+": "+it+" "+r.unit)}
                }
            }else{
                after.rooms.forEach{r->
                    writer.heading(both{it.room(r.room.kind,r.room.name)},16f)
                    r.items.forEach{entry->
                        writer.heading(both{it.element(entry.item)}+" · "+both{it.condition(entry.item.condition)},13f)
                        writeItemNotes(writer,entry.item,a,b){id,args->label(id,*args)}
                        if(entry.photos.isNotEmpty()){
                                if(entry.photos.any{it.annotation!=null})writer.paragraph("* "+label(R.string.mark_annotated)+" · "+label(R.string.mark_original_notice),9f)
                            entry.photos.forEachIndexed{i,p->writer.paragraph("${label(R.string.photos)} ${i+1}: "+photoCaption(a,b,p),8f)}
                            val columns=if(options.photosPerPage in listOf(9,12))3 else 2
                            entry.photos.mapIndexed{i,p->p to (label(R.string.photos)+" ${i+1}"+if(p.annotation!=null)" *" else "")}.chunked(options.photosPerPage).forEach{group->writer.photoPage(group,columns,(options.photosPerPage+columns-1)/columns,photoFile)}
                        }
                    }
                }
                writer.heading(label(R.string.handover),15f)
                after.records.forEach{r->writer.heading(both{it.recordKind(r.category)}+" · "+r.label,12f);writer.paragraph(recordText(a,b,r))}
            }
            val signatureGroups=if(options.comparison)listOf(label(R.string.before) to requireNotNull(before).signatures,label(R.string.after) to after.signatures)else listOf("" to after.signatures)
            signatureGroups.filter{it.second.isNotEmpty()}.forEach{(side,signatures)->
                writer.heading(listOf(label(R.string.signatures),side).filter{it.isNotBlank()}.joinToString(" · "),15f)
                signatures.forEach{sig->
                    writer.paragraph(sig.role+" · "+sig.name+" · "+a.date(sig.signedAt))
                    writer.signature(SignatureCodec.decode(sig.strokes))
                }
            }
            appendix?.let{aData->
                writer.startSection()
                writer.heading(label(R.string.signatures),18f)
                writer.paragraph("ID: "+aData.documentId+" · "+label(R.string.revision_number,aData.revision),10f)
                writer.paragraph(label(R.string.document_checksum)+": "+aData.hash,9f)
                writer.paragraph(label(R.string.exchange_disclaimer),10f)
                if(aData.attachments.isNotEmpty()){
                    writer.heading(label(R.string.documents),13f)
                    aData.attachments.forEach{writer.paragraph(it,9f)}
                }
                aData.parties.forEach{p->
                    writer.heading(p.role+" · "+p.name,13f)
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
        finally{document.close()}
    }
    private fun recordText(a:Labels,b:Labels?,record:HandoverRecord):String{
        val first=a.recordLines(record);val second=b?.recordLines(record)
        return first.mapIndexed{i,(key,value)->listOfNotNull(key,second?.getOrNull(i)?.first).distinct().joinToString(" / ")+": "+listOfNotNull(value,second?.getOrNull(i)?.second).distinct().joinToString(" / ")}.joinToString("\n")
    }
    private fun writeItemNotes(w:Writer,item:Item,a:Labels,b:Labels?,label:(Int,Array<out Any>)->String){
        // Use the same user-entered evidence in both languages, without translating it automatically.
        listOf(R.string.comment to item.comment,R.string.damage_size to item.damageSize,R.string.repair_cost to item.repairCost,R.string.repair_due to listOfNotNull(a.dateOnly(item.repairDue),b?.dateOnly(item.repairDue)).distinct().joinToString(" / "),R.string.repair_status to item.repairStatus).filter{it.second.isNotBlank()}.forEach{(k,v)->w.paragraph(label(k,emptyArray())+": "+v)}
        if(item.needsRepair)w.paragraph(label(R.string.repair_needed,emptyArray()))
    }
    private fun photoCaption(l:Labels,b:Labels?,p:Photo):String{
        fun label(id:Int)=listOfNotNull(l.s(id),b?.s(id)).distinct().joinToString(" / ")
        return listOfNotNull(label(R.string.added_date)+": "+l.date(p.createdAt),p.capturedAt?.let{label(R.string.capture_date)+": "+it}).joinToString(" · ")
    }
    private class Writer(val doc:PdfDocument,val width:Int,val height:Int){
        private val margin=34f
        private val content=(width-2*margin).toInt()
        private val bottom=height-45f
        private var page:PdfDocument.Page?=null
        private var y=50f
        private var number=0
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        private val canvas get()=requireNotNull(page).canvas
        private fun newPage(){
            if(page!=null)close()
            page=doc.startPage(PdfDocument.PageInfo.Builder(width,height,++number).create())
            paint.color=Color.rgb(8,127,131);canvas.drawRect(0f,0f,width.toFloat(),8f,paint)
            y=34f
        }
        private fun close(){
            paint.color=Color.DKGRAY;paint.textSize=9f;paint.typeface=Typeface.DEFAULT
            canvas.drawText("RentPDF · VLADI Mobile Tools & Vision",margin,height-22f,paint)
            canvas.drawText(number.toString(),width-margin-18,height-22f,paint)
            doc.finishPage(requireNotNull(page));page=null
        }
        fun finish(){if(page!=null)close()}
        private fun ensure(h:Float){if(page==null||y+h>bottom)newPage()}
        private fun layout(value:String,size:Float,bold:Boolean):StaticLayout {
            val tp=TextPaint(Paint.ANTI_ALIAS_FLAG).apply{color=if(bold)Color.rgb(38,52,61)else Color.DKGRAY;textSize=size;typeface=if(bold)Typeface.DEFAULT_BOLD else Typeface.DEFAULT}
            return StaticLayout.Builder.obtain(value,0,value.length,tp,content).setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build()
        }
        fun heading(text:String,size:Float){ensure(45f);paragraph(text,size,true)}
        fun paragraph(text:String,size:Float=11f,bold:Boolean=false){
            var remaining=text.ifBlank{"—"}
            while(remaining.isNotEmpty()){
                ensure(size*2+10)
                val all=layout(remaining,size,bold)
                var fit=0
                while(fit<all.lineCount && y+all.getLineBottom(fit)<=bottom-5)fit++
                if(fit==0){newPage();continue}
                val end=all.getLineEnd(fit-1).coerceAtLeast(1)
                val fragment=layout(remaining.substring(0,end),size,bold)
                canvas.save();canvas.translate(margin,y);fragment.draw(canvas);canvas.restore()
                y+=fragment.height+5
                remaining=remaining.substring(end)
                if(remaining.isNotEmpty())newPage()
            }
        }
        fun photoPage(entries:List<Pair<Photo?,String>>,columns:Int,rows:Int,photoFile:(Photo)->File){
            newPage()
            val gap=8f;val cellW=(content-gap*(columns-1))/columns;val cellH=(bottom-y-gap*(rows-1))/rows
            entries.forEachIndexed{i,(photo,caption)->
                val x=margin+(i%columns)*(cellW+gap);val top=y+(i/columns)*(cellH+gap)
                paint.color=Color.DKGRAY;paint.textSize=10f;canvas.drawText(caption,x,top+12,paint)
                paint.color=Color.LTGRAY;paint.style=Paint.Style.STROKE;canvas.drawRect(x,top+17,x+cellW,top+cellH,paint);paint.style=Paint.Style.FILL
                photo?.let{p->
                    val bitmap=runCatching{
                        val f=photoFile(p);val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                        BitmapFactory.decodeFile(f.path,bounds)
                        var sample=1
                        while(maxOf(bounds.outWidth,bounds.outHeight)/sample>1400)sample*=2
                        val image=BitmapFactory.decodeFile(f.path,BitmapFactory.Options().apply{inSampleSize=sample})
                        if(image!=null&&f.extension=="img"){
                            val exif=runCatching{androidx.exifinterface.media.ExifInterface(f.path)}.getOrNull()
                            val matrix=Matrix().apply{if(exif?.isFlipped==true)postScale(-1f,1f);postRotate((exif?.rotationDegrees?:0).toFloat())}
                            val adjusted=Bitmap.createBitmap(image,0,0,image.width,image.height,matrix,true)
                            if(adjusted!==image)image.recycle()
                            adjusted
                        }else image
                    }.getOrNull()
                    bitmap?.let{bm->try{
                        val scale=minOf(cellW/bm.width,(cellH-17)/bm.height)
                        val w=bm.width*scale;val h=bm.height*scale
                        canvas.drawBitmap(bm,null,RectF(x+(cellW-w)/2,top+17+(cellH-17-h)/2,x+(cellW+w)/2,top+17+(cellH-17+h)/2),null)
                    }finally{bm.recycle()}}
                }
            }
            y=bottom
        }
        fun startSection(){newPage()}
        fun signaturePng(file:File){
            ensure(110f)
            val image=requireNotNull(BitmapFactory.decodeFile(file.path))
            try{
                val scale=minOf(260f/image.width,90f/image.height)
                canvas.drawBitmap(image,null,RectF(margin,y,margin+image.width*scale,y+image.height*scale),null)
                y+=image.height*scale+12
            }finally{image.recycle()}
        }
        fun signature(strokes:List<List<Point>>){
            ensure(95f);paint.color=Color.rgb(38,52,61);paint.strokeWidth=1.6f;paint.strokeCap=Paint.Cap.ROUND
            strokes.forEach{stroke->stroke.zipWithNext().forEach{(a,b)->canvas.drawLine(margin+a.x*240,y+a.y*75,margin+b.x*240,y+b.y*75,paint)}}
            y+=85
        }
    }
}
