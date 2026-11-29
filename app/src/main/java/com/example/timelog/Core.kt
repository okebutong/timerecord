package com.example.timelog
import android.app.*
import android.content.*
import android.database.sqlite.*
import android.os.Build
import java.text.SimpleDateFormat
import java.util.*
const val MIN=60000L
const val HALF=30*MIN
fun minute(t:Long)=t/MIN*MIN
fun slotOf(t:Long)=t/HALF*HALF
fun dayStart(offset:Int):Long=Calendar.getInstance().apply {
 add(Calendar.DAY_OF_YEAR,offset); set(Calendar.HOUR_OF_DAY,0); set(Calendar.MINUTE,0); set(Calendar.SECOND,0); set(Calendar.MILLISECOND,0)
}.timeInMillis
fun hhmm(t:Long)=SimpleDateFormat("HH:mm",Locale.getDefault()).format(Date(t))
fun stamp(t:Long)=SimpleDateFormat("MM/dd HH:mm",Locale.getDefault()).format(Date(t))
fun boundary(c:Context,t:Long):Long { val x=Calendar.getInstance().apply {timeInMillis=t}; return minute(t)-(x.get(Calendar.MINUTE)%P.interval(c))*MIN }
fun weekStart():Long=Calendar.getInstance().apply {timeInMillis=dayStart(0); add(Calendar.DAY_OF_YEAR,-((get(Calendar.DAY_OF_WEEK)+5)%7))}.timeInMillis
data class Rec(val slot:Long,val end:Long,val tag:String,val note:String)
class Db(c:Context):SQLiteOpenHelper(c.applicationContext,"log.db",null,2) {
 override fun onCreate(d:SQLiteDatabase){d.execSQL("CREATE TABLE r(slot INTEGER PRIMARY KEY, end INTEGER NOT NULL, tag TEXT NOT NULL, note TEXT NOT NULL DEFAULT '')")}
 override fun onUpgrade(d:SQLiteDatabase,o:Int,n:Int){if(o<2){d.execSQL("ALTER TABLE r ADD COLUMN end INTEGER NOT NULL DEFAULT 0");d.execSQL("UPDATE r SET end=slot+1800000")}}
 fun range(a:Long,b:Long):List<Rec>{val l=mutableListOf<Rec>();readableDatabase.rawQuery("SELECT slot,end,tag,note FROM r WHERE slot<? AND end>? ORDER BY slot",arrayOf(b.toString(),a.toString())).use{while(it.moveToNext())l.add(Rec(it.getLong(0),it.getLong(1),it.getString(2),it.getString(3)))};return l}
 private fun insert(d:SQLiteDatabase,a:Long,b:Long,tag:String,note:String){if(b<=a)return;d.insertOrThrow("r",null,ContentValues().apply{put("slot",a);put("end",b);put("tag",tag);put("note",note)})}
 fun write(a:Long,b:Long,tag:String,note:String,replace:Boolean=false){if(b<=a)return;val d=writableDatabase;d.beginTransaction();try{val hits=range(a,b);if(replace){hits.forEach{r->d.delete("r","slot=?",arrayOf(r.slot.toString()));insert(d,r.slot,a.coerceAtMost(r.end),r.tag,r.note);insert(d,b.coerceAtLeast(r.slot),r.end,r.tag,r.note)};insert(d,a,b,tag,note)}else{var pos=a;hits.forEach{r->insert(d,pos,minOf(b,r.slot),tag,note);pos=maxOf(pos,r.end)};insert(d,pos,b,tag,note)};d.setTransactionSuccessful()}finally{d.endTransaction()}}
 fun gaps(a:Long,b:Long):List<Pair<Long,Long>>{if(b<=a)return emptyList();var p=a;val out=mutableListOf<Pair<Long,Long>>();range(a,b).forEach{r->if(r.slot>p)out.add(p to minOf(b,r.slot));p=maxOf(p,r.end)};if(p<b)out.add(p to b);return out}
 fun top(n:Int):List<String> = range(0,System.currentTimeMillis()).groupingBy{it.tag}.eachCount().entries.sortedByDescending{it.value}.take(n).map{it.key}
 fun tasks(tag:String)=range(0,System.currentTimeMillis()).asReversed().filter{it.tag==tag&&it.note.isNotBlank()}.map{it.note}.distinct().take(8)
}
object P {
    const val DEF = "工作,学习,吃饭,休息,睡觉,通勤,运动,娱乐,家务,社交"
    fun sp(c: Context) = c.getSharedPreferences("p", Context.MODE_PRIVATE)

    fun interval(c: Context) = sp(c).getInt("interval", 30)
    fun tags(c: Context): List<String> {
        val l = sp(c).getString("tags", DEF)!!.split(",", "，").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        return if (l.isEmpty()) DEF.split(",") else l
    }

    fun setTags(c: Context, s: String) = sp(c).edit().putString("tags", s).apply()
    fun qs(c: Context) = sp(c).getInt("qs", 23 * 60)
    fun qe(c: Context) = sp(c).getInt("qe", 7 * 60)
    fun setQ(c: Context, s: Int, e: Int) = sp(c).edit().putInt("qs", s).putInt("qe", e).apply()

    /** 免打扰时段（开始==结束 表示不启用，支持跨午夜） */
    fun inQuiet(c: Context, t: Long): Boolean {
        val cal = Calendar.getInstance().apply { timeInMillis = t }
        val m = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val s = qs(c)
        val e = qe(c)
        return when {
            s == e -> false
            s < e -> m in s until e
            else -> m >= s || m < e
        }
    }
}


object Timer {
 fun start(c:Context)=P.sp(c).getLong("timerStart",0)
 fun tag(c:Context)=P.sp(c).getString("timerTag","")!!
 fun begin(c:Context,tag:String,note:String){if(start(c)!=0L)return;P.sp(c).edit().putLong("timerStart",minute(System.currentTimeMillis())).putString("timerTag",tag).putString("timerNote",note).commit();LogWidget.refresh(c)}
 fun stop(c:Context){val s=start(c);if(s==0L)return;val e=minute(System.currentTimeMillis());if(e<=s)return;Db(c).use{it.write(s,e,tag(c),P.sp(c).getString("timerNote","")!!)};P.sp(c).edit().remove("timerStart").commit();LogWidget.refresh(c)}
}
fun pending(c:Context):List<Pair<Long,Long>> {
 val end=boundary(c,System.currentTimeMillis());val start=maxOf(dayStart(-1),P.sp(c).getLong("trackingSince",end-P.interval(c)*MIN))
 val step=P.interval(c)*MIN
 return Db(c).use{db->generateSequence(start){it+step}.takeWhile{it<end}.filter{!P.inQuiet(c,it)}.flatMap{db.gaps(it,minOf(it+step,end)).asSequence()}.filter{Timer.start(c)==0L||it.second<=Timer.start(c)}.toList()}
}
object Sched {
 const val CH="log";const val NID=1
 val F=PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
 fun schedule(c:Context){val now=System.currentTimeMillis();if(!P.sp(c).contains("trackingSince"))P.sp(c).edit().putLong("trackingSince",boundary(c,now)).apply()
 val am=c.getSystemService(AlarmManager::class.java);val t=boundary(c,now)+P.interval(c)*MIN;val pi=PendingIntent.getBroadcast(c,0,Intent(c,AlarmRcv::class.java),F)
 if(Build.VERSION.SDK_INT<31||am.canScheduleExactAlarms())am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,t,pi)else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,t,pi)
 }
 fun notifyNow(c:Context){val gaps=pending(c);if(gaps.isEmpty()||P.inQuiet(c,System.currentTimeMillis()))return;val (a,b)=gaps.first();val nm=c.getSystemService(NotificationManager::class.java);nm.createNotificationChannel(NotificationChannel(CH,"记录提醒",NotificationManager.IMPORTANCE_HIGH))
 val open=Intent(c,QuickActivity::class.java).putExtra("a",a).putExtra("b",b)
 val builder=Notification.Builder(c,CH).setSmallIcon(R.drawable.ic_clock).setContentTitle("待补记 "+gaps.size+" 个时段").setContentText(stamp(a)+" 至 "+stamp(b)).setAutoCancel(true).setContentIntent(PendingIntent.getActivity(c,11,open,F))
 val tags=Db(c).use{(it.top(2)+P.tags(c)).distinct().take(2)}
 tags.forEachIndexed{i,t->builder.addAction(Notification.Action.Builder(0,t,PendingIntent.getBroadcast(c,20+i,Intent(c,ActRcv::class.java).putExtra("a",a).putExtra("b",b).putExtra("tag",t),F)).build())}
 builder.addAction(Notification.Action.Builder(0,"选择任务",PendingIntent.getActivity(c,11,open,F)).build());nm.notify(NID,builder.build())
 }
}
class AlarmRcv:BroadcastReceiver(){override fun onReceive(c:Context,i:Intent){Sched.schedule(c);Signals.collect(c);Sched.notifyNow(c);Reports.check(c);LogWidget.refresh(c)}}
class BootRcv:BroadcastReceiver(){override fun onReceive(c:Context,i:Intent){Sched.schedule(c);LogWidget.refresh(c)}}
class ActRcv:BroadcastReceiver(){override fun onReceive(c:Context,i:Intent){val a=i.getLongExtra("a",0);val b=i.getLongExtra("b",0);val tag=i.getStringExtra("tag")?:return;if(a>0&&b>a)Db(c).use{it.write(a,b,tag,"")};c.getSystemService(NotificationManager::class.java).cancel(Sched.NID);Sched.notifyNow(c);LogWidget.refresh(c)}}
