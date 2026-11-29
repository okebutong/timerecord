package com.example.timelog
import android.app.*
import android.content.*
import android.os.Bundle
import android.widget.*
import android.graphics.*
import android.view.View
import java.util.*
import java.io.File
fun totals(c:Context,a:Long,b:Long):Map<String,Long> = Db(c).use{db->db.range(a,b).groupBy{it.tag.substringBefore("/")}.mapValues{(_,rs)->rs.sumOf{(minOf(b,it.end)-maxOf(a,it.slot))/MIN}}}
fun report(c:Context,a:Long,b:Long):String{val now=totals(c,a,b);val prev=totals(c,a-(b-a),a);return buildString{appendLine("# 时间复盘 "+stamp(a)+" 至 "+stamp(b));appendLine();appendLine("已记录："+now.values.sum()+" 分钟");appendLine("未记录（含免打扰）："+((b-a)/MIN-now.values.sum())+" 分钟");appendLine();appendLine("| 分类 | 本期分钟 | 上期分钟 | 变化 |");appendLine("| --- | ---: | ---: | ---: |");(now.keys+prev.keys).sorted().forEach{t->val n=now[t]?:0;val p=prev[t]?:0;appendLine("| "+t.replace("|"," ")+" | "+n+" | "+p+" | "+(n-p)+" |")};appendLine();appendLine(Signals.summarize(c,a,b));appendLine("## 个人复盘");appendLine("- 满意的地方：");appendLine("- 可以重新分配的时间：");appendLine("- 下一步行动：")}}
object Reports{
 fun check(c:Context){val cal=Calendar.getInstance();if(cal.get(Calendar.DAY_OF_WEEK)!=Calendar.SUNDAY||cal.get(Calendar.HOUR_OF_DAY)<21)return;val a=weekStart();val key="report:"+a;if(P.sp(c).contains(key))return;val s=report(c,a,minute(System.currentTimeMillis()));File(c.filesDir,"week_"+a+".md").writeText(s);P.sp(c).edit().putBoolean(key,true).apply()}
}
class StatsActivity:Screen(){
 var mode=0
 override fun onCreate(b:Bundle?){super.onCreate(b);render()}
 fun render(){page("时间统计");val bar=LinearLayout(this);listOf("日","周","月").forEachIndexed{i,s->bar.addView(Ui.chip(this,s,0xFFE5EBE8.toInt()){mode=i;render()},LinearLayout.LayoutParams(0,-2,1f))};root.addView(bar)
 val a=when(mode){0->dayStart(0);1->weekStart();else->Calendar.getInstance().apply{timeInMillis=dayStart(0);set(Calendar.DAY_OF_MONTH,1)}.timeInMillis};val b=minute(System.currentTimeMillis());if(b<=a)return
 val data=totals(this,a,b);label("已记录 "+data.values.sum()+" 分钟",22f);label("未记录 "+((b-a)/MIN-data.values.sum())+" 分钟（含免打扰）")
 data.entries.sortedByDescending{it.value}.forEach{(tag,n)->label(tag+"  "+n/60+"小时 "+n%60+"分钟");val p=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);p.max=maxOf(1,data.values.sum().toInt());p.progress=n.toInt();root.addView(p)}
 label("每日投入趋势",20f);data.keys.sorted().forEach{tag->label(tag);val values=mutableListOf<Long>();var d=a;while(d<b){val next=Calendar.getInstance().apply{timeInMillis=d;add(Calendar.DAY_OF_YEAR,1)}.timeInMillis;values.add(totals(this,d,minOf(next,b))[tag]?:0L);d=next};root.addView(Trend(this,values),LinearLayout.LayoutParams(-1,160))}
 label(Signals.summarize(this,a,b),14f)
 button("分享本期 Markdown"){share(report(this,a,b))}
 File(filesDir,".").listFiles()?.filter{it.name.startsWith("week_")&&it.extension=="md"}?.sortedByDescending{it.name}?.take(8)?.forEach{f->button("分享周报 "+stamp(f.nameWithoutExtension.removePrefix("week_").toLong())){share(f.readText())}}
 }
 fun share(s:String){startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/markdown").putExtra(Intent.EXTRA_TEXT,s),"分享 Markdown"))}
}
class Trend(c:Context,val values:List<Long>):View(c){val paint=Paint(3);override fun onDraw(canvas:Canvas){super.onDraw(canvas);val max=maxOf(1L,values.maxOrNull()?:0);val w=width.toFloat()/maxOf(1,values.size);values.forEachIndexed{i,n->paint.color=0xFF78958B.toInt();val h=(height-24)*n.toFloat()/max;canvas.drawRect(i*w+2,height-24-h,(i+1)*w-2,height-24f,paint);if(values.size<=7){paint.color=0xFF48544F.toInt();paint.textSize=20f;canvas.drawText(n.toString(),i*w+3,height-3f,paint)}}}}
