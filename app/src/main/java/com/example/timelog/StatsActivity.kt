package com.example.timelog
import android.app.*
import android.content.*
import android.os.Bundle
import java.util.*
import java.io.File
import android.net.Uri
import android.database.Cursor
import android.database.MatrixCursor
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
fun duration(ms:Long):String{val s=maxOf(0L,ms)/1000;return if(s<60)s.toString()+"秒" else if(s<3600)(s/60).toString()+"分" else (s/3600).toString()+"小时 "+(s%3600/60)+"分"}
fun period(mode:Int,offset:Int):Pair<Long,Long>{val c=Calendar.getInstance().apply{timeInMillis=dayStart(0);when(mode){1->{add(Calendar.DAY_OF_YEAR,-((get(Calendar.DAY_OF_WEEK)+5)%7));add(Calendar.WEEK_OF_YEAR,offset)};2->{set(Calendar.DAY_OF_MONTH,1);add(Calendar.MONTH,offset)};else->add(Calendar.DAY_OF_YEAR,offset)}};val a=c.timeInMillis;when(mode){1->c.add(Calendar.WEEK_OF_YEAR,1);2->c.add(Calendar.MONTH,1);else->c.add(Calendar.DAY_OF_YEAR,1)};return a to minOf(c.timeInMillis,System.currentTimeMillis())}
fun appCategory(c:Context,p:String):String=P.sp(c).getString("appCategory:"+p,null)?:when{p=="com.tencent.mm"->"社交";p.contains("qqmusic")||p.contains("music")||p.contains("video")->"娱乐";p.contains("shanbay")||p.contains("weread")->"学习";p.contains("taobao")||p.contains("jingdong")->"购物";p.contains("alipay")||p.contains("autonavi")->"生活";else->"未分类"}
fun report(c:Context,a:Long,b:Long):String{
 Signals.collect(c);val rows=SignalDb(c).use{it.range(a,b)};val manual=Db(c).use{it.range(a,b)}
 return buildString{
 appendLine("# 时间记录 "+stamp(a)+" 至 "+stamp(b));appendLine()
 appendLine("## 汇总");appendLine("| 类别 | 时长 |");appendLine("| --- | --- |")
 appendLine("| 手动活动 | "+duration(manual.sumOf{minOf(b,it.end)-maxOf(a,it.slot)})+" |")
 listOf("app" to "前台软件","audio" to "已识别媒体播放").forEach{(k,t)->appendLine("| "+t+" | "+duration(Signals.union(rows.filter{it.kind==k}.map{it.start to it.end}))+" |")}
 appendLine();appendLine("媒体监测覆盖："+duration(Signals.union(rows.filter{it.kind=="mediaCoverage"}.map{it.start to it.end})))
 appendLine();appendLine("## 活动分类");manual.groupBy{it.tag}.forEach{(tag,v)->appendLine("- "+tag+": "+duration(v.sumOf{minOf(b,it.end)-maxOf(a,it.slot)}))}
 appendLine();appendLine("## 前台软件");appendLine("| 分类 | 软件 | 开始 | 结束 | 时长 |");appendLine("| --- | --- | --- | --- | --- |")
 Signals.merged(rows.filter{it.kind=="app"}).forEach{r->appendLine("| "+appCategory(c,r.pkg)+" | "+Signals.name(c,r.pkg).replace("|"," ")+" | "+stamp(r.start)+" | "+stamp(r.end)+" | "+duration(r.end-r.start)+" |")}
 appendLine();appendLine("## 媒体播放");appendLine("| 软件 | 开始 | 结束 | 时长 |");appendLine("| --- | --- | --- | --- |")
 Signals.merged(rows.filter{it.kind=="audio"}).forEach{r->appendLine("| "+Signals.name(c,r.pkg).replace("|"," ")+" | "+stamp(r.start)+" | "+stamp(r.end)+" | "+duration(r.end-r.start)+" |")}
 }
}
object Reports{
 fun check(c:Context){val cal=Calendar.getInstance();if(cal.get(Calendar.DAY_OF_WEEK)!=Calendar.SUNDAY||cal.get(Calendar.HOUR_OF_DAY)<21)return;val a=weekStart();val key="report:"+a;if(P.sp(c).contains(key))return;File(c.filesDir,"week_"+a+".md").writeText(report(c,a,System.currentTimeMillis()));P.sp(c).edit().putBoolean(key,true).apply()}
}
fun shareReport(c:Activity,content:String,name:String){val folder=File(c.cacheDir,"reports").apply{mkdirs()};val f=File(folder,name.replace(Regex("[^a-zA-Z0-9_.-]"),"_"));f.writeText(content);val uri=Uri.Builder().scheme("content").authority(c.packageName+".reports").appendPath(f.name).build();val i=Intent(Intent.ACTION_SEND).setType("text/markdown").putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);i.clipData=ClipData.newUri(c.contentResolver,f.name,uri);c.startActivity(Intent.createChooser(i,"分享 Markdown 文件"))}
class ReportProvider:ContentProvider(){
 override fun onCreate()=true
 private fun file(uri:Uri):File{val name=uri.lastPathSegment?:throw IllegalArgumentException();require(uri.pathSegments.size==1&&name.matches(Regex("[a-zA-Z0-9_.-]+"))&&name.endsWith(".md"));return File(File(context!!.cacheDir,"reports"),name)}
 override fun getType(uri:Uri)="text/markdown"
 override fun openFile(uri:Uri,mode:String):ParcelFileDescriptor{require(mode=="r");return ParcelFileDescriptor.open(file(uri),ParcelFileDescriptor.MODE_READ_ONLY)}
 override fun query(uri:Uri,projection:Array<out String>?,selection:String?,selectionArgs:Array<out String>?,sortOrder:String?):Cursor{val f=file(uri);val cols=projection?.toList()?.toTypedArray()?:arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE);return MatrixCursor(cols).apply{addRow(cols.map{when(it){OpenableColumns.DISPLAY_NAME->f.name;OpenableColumns.SIZE->f.length();else->null}})}}
 override fun insert(uri:Uri,values:ContentValues?):Uri?=throw UnsupportedOperationException()
 override fun delete(uri:Uri,selection:String?,selectionArgs:Array<out String>?):Int=throw UnsupportedOperationException()
 override fun update(uri:Uri,values:ContentValues?,selection:String?,selectionArgs:Array<out String>?):Int=throw UnsupportedOperationException()
}
class StatsActivity:Screen(){override fun onCreate(b:Bundle?){super.onCreate(b);startActivity(Intent(this,MainActivity::class.java).putExtra("tab",2));finish()}}
