package com.example.timelog

import android.app.AppOpsManager
import android.app.AlertDialog
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.*
import android.database.sqlite.*
import android.media.session.*
import android.os.*
import android.service.notification.NotificationListenerService
import android.provider.Settings
import android.widget.Toast

data class Signal(val kind:String,val pkg:String,val start:Long,val end:Long)
class SignalDb(c:Context):SQLiteOpenHelper(c.applicationContext,"signals.db",null,1){
 override fun onCreate(d:SQLiteDatabase){d.execSQL("CREATE TABLE signal(kind TEXT NOT NULL,pkg TEXT NOT NULL,start INTEGER NOT NULL,end INTEGER NOT NULL,PRIMARY KEY(kind,pkg,start))");d.execSQL("CREATE INDEX signal_end ON signal(end)")}
 override fun onUpgrade(d:SQLiteDatabase,o:Int,n:Int){}
 fun add(kind:String,pkg:String,a:Long,b:Long){if(b<=a)return;writableDatabase.insertWithOnConflict("signal",null,ContentValues().apply{put("kind",kind);put("pkg",pkg);put("start",a);put("end",b)},SQLiteDatabase.CONFLICT_REPLACE)}
 fun range(a:Long,b:Long):List<Signal>{val out=mutableListOf<Signal>();readableDatabase.rawQuery("SELECT kind,pkg,start,end FROM signal WHERE start<? AND end>? ORDER BY start",arrayOf(b.toString(),a.toString())).use{while(it.moveToNext())out.add(Signal(it.getString(0),it.getString(1),maxOf(a,it.getLong(2)),minOf(b,it.getLong(3))))};return out}
 fun deleteUsageFrom(a:Long){writableDatabase.execSQL("UPDATE signal SET end=? WHERE kind IN ('app','screen','usageCoverage') AND start<? AND end>?",arrayOf(a,a,a));writableDatabase.delete("signal","kind IN ('app','screen','usageCoverage') AND start>=?",arrayOf(a.toString()))}
 fun clear(){writableDatabase.delete("signal",null,null)}
}
object Signals{
 fun usageAllowed(c:Context):Boolean=c.getSystemService(AppOpsManager::class.java).unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,android.os.Process.myUid(),c.packageName)==AppOpsManager.MODE_ALLOWED
 fun mediaAllowed(c:Context)=c.getSystemService(android.app.NotificationManager::class.java).isNotificationListenerAccessGranted(ComponentName(c,MediaWatch::class.java))
 fun name(c:Context,p:String):String=if(p=="com.tencent.mm")"微信" else try{val pm=c.packageManager;pm.getApplicationLabel(pm.getApplicationInfo(p,0)).toString()}catch(e:Exception){p}
 // Rebuild recent history from OS events, tracking individual activity instances.
 @Synchronized fun collect(c:Context){
 if(!usageAllowed(c)||!P.sp(c).getBoolean("usageOn",false))return
 val prefs=P.sp(c);val now=System.currentTimeMillis();val since=prefs.getLong("usageSince",now)
 val cursor=prefs.getLong("usageCursor",since)
 val rebuild=!prefs.getBoolean("usageV4",false)
 val a=maxOf(since,if(rebuild) now-3*86400000L else cursor-10*60000L,now-3*86400000L)
 if(now<=a)return
 val events=c.getSystemService(UsageStatsManager::class.java).queryEvents(maxOf(0,a-86400000L),now)?:return
 var screen:Boolean?=null;var locked=false;var pos=a
 val resumed=linkedMapOf<String,String>()
 val out=mutableListOf<Signal>()
 fun add(k:String,p:String,s:Long,e:Long){if(e<=s)return;val last=out.lastOrNull();if(last!=null&&last.kind==k&&last.pkg==p&&last.end==s){out[out.lastIndex]=last.copy(end=e)}else out.add(Signal(k,p,s,e))}
 fun flush(t:Long){val e=t.coerceIn(a,now);if(e<=pos)return;val app=resumed.values.lastOrNull();if(screen==true&&!locked){add("screen","",pos,e);if(app!=null)add("app",app,pos,e)};if(screen!=null)add("usageCoverage","",pos,e);pos=e}
 val ev=UsageEvents.Event()
 while(events.hasNextEvent()){events.getNextEvent(ev);if(ev.timeStamp>=a)flush(ev.timeStamp)
 val p=ev.packageName.orEmpty();val key=p+"/"+ev.className.orEmpty()
 when(ev.eventType){
 UsageEvents.Event.SCREEN_INTERACTIVE->screen=true
 UsageEvents.Event.SCREEN_NON_INTERACTIVE->screen=false
 UsageEvents.Event.KEYGUARD_SHOWN->locked=true
 UsageEvents.Event.KEYGUARD_HIDDEN->{locked=false;screen=true}
 UsageEvents.Event.ACTIVITY_RESUMED->{resumed.remove(key);resumed[key]=p;if(screen!=true&&!locked)screen=true}
 UsageEvents.Event.ACTIVITY_PAUSED,UsageEvents.Event.ACTIVITY_STOPPED->resumed.remove(key)
 UsageEvents.Event.DEVICE_SHUTDOWN,UsageEvents.Event.DEVICE_STARTUP->{screen=null;locked=false;resumed.clear()}
 }}
 flush(now)
 SignalDb(c).use{db->val d=db.writableDatabase;d.beginTransaction();try{db.deleteUsageFrom(a);out.forEach{db.add(it.kind,it.pkg,it.start,it.end)};d.setTransactionSuccessful()}finally{d.endTransaction()}}
 prefs.edit().putLong("usageCursor",now).putBoolean("usageV4",true).apply()
 }
 // Accessibility windows supplement only gaps in system foreground history.
 fun rows(c:Context,a:Long,b:Long):List<Signal>{
 val raw=SignalDb(c).use{it.range(a,b)}
 val system=merged(raw.filter{it.kind=="app"}).sortedBy{it.start}
 val extra=mutableListOf<Signal>();val fallback=merged(raw.filter{it.kind=="windowApp"})
 var i=0
 fallback.forEach{r->var pos=r.start;while(i<system.size&&system[i].end<=pos)i++;var j=i
 while(j<system.size&&system[j].start<r.end){val x=system[j];if(x.start>pos)extra.add(Signal("app",r.pkg,pos,minOf(x.start,r.end)));pos=maxOf(pos,x.end);if(pos>=r.end)break;j++}
 if(pos<r.end)extra.add(Signal("app",r.pkg,pos,r.end))
 }
 return raw.filter{it.kind!="windowApp"}+extra
 }
 fun merged(rows:List<Signal>):List<Signal> = rows.groupBy{it.kind to it.pkg}.values.flatMap{group->val result=mutableListOf<Signal>();group.sortedBy{it.start}.forEach{s->val last=result.lastOrNull();if(last!=null&&s.start<=last.end)result[result.lastIndex]=last.copy(end=maxOf(last.end,s.end))else result.add(s)};result}.sortedBy{it.start}
 fun union(xs:List<Pair<Long,Long>>):Long{var end=Long.MIN_VALUE;var total=0L;xs.sortedBy{it.first}.forEach{(a,b)->if(b>a){total+=maxOf(0L,b-maxOf(a,end));end=maxOf(end,b)}};return total}
 fun intersection(a:List<Pair<Long,Long>>,b:List<Pair<Long,Long>>):Long=union(a.flatMap{x->b.map{y->maxOf(x.first,y.first) to minOf(x.second,y.second)}})
 fun summarize(c:Context,a:Long,b:Long):String{
 collect(c);val rows=rows(c,a,b)
 fun spans(kind:String)=rows.filter{it.kind==kind}.map{it.start to it.end}
 fun mins(ms:Long)=ms/60000L
 val audio=spans("audio");val selected=P.sp(c).getStringSet("distractingApps",emptySet())?:emptySet()
 val distractions=audio+rows.filter{it.kind=="app"&&it.pkg in selected}.map{it.start to it.end}
 val learning=Db(c).use{it.range(a,b)}.filter{it.tag.substringBefore("/")=="学习"}.map{maxOf(a,it.slot) to minOf(b,it.end)}
 val total=union(learning);val overlap=intersection(learning,distractions)
 val mediaCoverage=spans("mediaCoverage");val usageCoverage=spans("usageCoverage")
 val coverage=if(selected.isEmpty())intersection(learning,mediaCoverage) else intersection(learning,mediaCoverage.flatMap{x->usageCoverage.map{y->maxOf(x.first,y.first) to minOf(x.second,y.second)}})
 val knownClear=maxOf(0L,coverage-intersection(learning,mediaCoverage.flatMap{x->distractions.map{y->maxOf(x.first,y.first) to minOf(x.second,y.second)}}))
 return buildString{
 appendLine("## 手机行为监测")
 appendLine("屏幕交互： "+mins(union(spans("screen")))+" 分钟")
 appendLine("已识别媒体播放： "+mins(union(audio))+" 分钟")
 appendLine("应用监测覆盖： "+mins(union(usageCoverage))+" 分钟")
 appendLine("媒体监测覆盖： "+mins(union(mediaCoverage))+" 分钟")
 appendLine("学习记录： "+mins(total)+" 分钟")
 appendLine("学习期间媒体/指定应用干扰： "+mins(overlap)+" 分钟")
 appendLine("学习期间已监测覆盖： "+mins(coverage)+" 分钟（未覆盖不能视为专注）")
 if(selected.isEmpty())appendLine("学习期间已监测且无识别媒体： "+mins(knownClear)+" 分钟")
 listOf("app" to "前台应用","audio" to "媒体播放应用","service" to "前台服务（不等于实际使用）").forEach{(kind,title)->appendLine();appendLine("### "+title);rows.filter{it.kind==kind}.groupBy{it.pkg.substringBefore("/")}.mapValues{(_,v)->union(v.map{it.start to it.end})}.entries.sortedByDescending{it.value}.forEach{(p,n)->appendLine(name(c,p)+"： "+mins(n)+" 分钟")}}
 }
 }
}
class MediaWatch:NotificationListenerService(){
 private val handler=Handler(Looper.getMainLooper())
 private var manager:MediaSessionManager?=null
 private var last=0L
 private var playing=emptySet<String>()
 private val callbacks=mutableMapOf<MediaSession.Token,Pair<MediaController,MediaController.Callback>>()
 private val listener=MediaSessionManager.OnActiveSessionsChangedListener{sync()}
 private val tick=object:Runnable{override fun run(){sync();handler.postDelayed(this,10000)}}
 private fun persist(now:Long){if(last>0&&now-last in 1..30000L&&P.sp(this).getBoolean("mediaOn",false)){SignalDb(this).use{db->db.add("mediaCoverage","",last,now);playing.forEach{db.add("audio",it,last,now)}}};last=now}
 private fun sync(){val now=System.currentTimeMillis();persist(now);val m=manager?:return
 if(!P.sp(this).getBoolean("mediaOn",false)){playing=emptySet();last=0;return}
 val cs=try{m.getActiveSessions(ComponentName(this,MediaWatch::class.java))}catch(e:SecurityException){last=0;playing=emptySet();return}
 val tokens=cs.map{it.sessionToken}.toSet();callbacks.keys.filter{it !in tokens}.toList().forEach{t->callbacks.remove(t)?.let{it.first.unregisterCallback(it.second)}}
 cs.forEach{controller->if(controller.sessionToken !in callbacks){val cb=object:MediaController.Callback(){override fun onPlaybackStateChanged(state:PlaybackState?){sync()};override fun onSessionDestroyed(){sync()}};controller.registerCallback(cb,handler);callbacks[controller.sessionToken]=controller to cb}}
 playing=cs.filter{it.playbackState?.state==PlaybackState.STATE_PLAYING}.map{it.packageName}.toSet();last=now
 }
 override fun onNotificationPosted(sbn:android.service.notification.StatusBarNotification?){handler.post{sync()}}
 override fun onNotificationRemoved(sbn:android.service.notification.StatusBarNotification?){handler.post{sync()}}
 override fun onListenerConnected(){super.onListenerConnected();manager=getSystemService(MediaSessionManager::class.java);try{manager?.addOnActiveSessionsChangedListener(listener,ComponentName(this,MediaWatch::class.java),handler)}catch(e:SecurityException){};handler.removeCallbacks(tick);tick.run()}
 override fun onListenerDisconnected(){persist(System.currentTimeMillis());last=0;playing=emptySet();handler.removeCallbacks(tick);manager?.removeOnActiveSessionsChangedListener(listener);callbacks.values.forEach{it.first.unregisterCallback(it.second)};callbacks.clear();manager=null;super.onListenerDisconnected()}
 override fun onDestroy(){handler.removeCallbacks(tick);manager?.removeOnActiveSessionsChangedListener(listener);callbacks.values.forEach{it.first.unregisterCallback(it.second)};callbacks.clear();super.onDestroy()}
}
class MonitorActivity:Screen(){
 override fun onCreate(b:Bundle?){super.onCreate(b)}
 override fun onResume(){super.onResume();render()}
 fun render(){page("手机行为监测");label("只记录应用包名、时间区间和播放状态。本地保存，不读取通知内容、歌曲名称、屏幕画面或音频。")
 button("前台窗口辅助监测（可选）"){AlertDialog.Builder(this).setTitle("辅助监测").setMessage("仅使用窗口事件的应用包名与时间，不读取聊天、文字、窗口内容或屏幕画面。系统可能不提供分身用户的事件。开启后用于填补前台统计缺口。").setPositiveButton("前往系统设置"){_,_->startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))}.setNegativeButton("取消",null).show()}
 val connected=WindowWatch.connected
 label("窗口辅助服务："+if(connected)"已连接" else "未连接",14f)
 button("辅助采集："+if(P.sp(this).getBoolean("windowOn",false))"开启" else "关闭"){P.sp(this).edit().putBoolean("windowOn",!P.sp(this).getBoolean("windowOn",false)).apply();render()}
 button("应用使用权限："+if(Signals.usageAllowed(this))"已授权" else "未授权"){startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))}
 button("应用监测："+if(P.sp(this).getBoolean("usageOn",false))"开启" else "关闭"){val on=!P.sp(this).getBoolean("usageOn",false);val now=System.currentTimeMillis();P.sp(this).edit().putBoolean("usageOn",on).putLong("usageSince",now).putLong("usageCursor",now).apply();render()}
 button("媒体状态权限："+if(Signals.mediaAllowed(this))"已授权" else "未授权"){startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))}
 button("媒体监测："+if(P.sp(this).getBoolean("mediaOn",false))"开启" else "关闭"){val enabled=!P.sp(this).getBoolean("mediaOn",false);P.sp(this).edit().putBoolean("mediaOn",enabled).apply();if(enabled&&Signals.mediaAllowed(this))NotificationListenerService.requestRebind(ComponentName(this,MediaWatch::class.java));render()}
 label("所有已识别媒体播放默认计为学习干扰。可额外指定前台应用。")
 val pkgs=SignalDb(this).use{it.range(dayStart(-30),System.currentTimeMillis())}.filter{it.kind=="app"&&it.pkg!=packageName}.map{it.pkg}.distinct().sortedBy{Signals.name(this,it)}
 button("选择干扰应用"){if(pkgs.isEmpty()){label("暂无应用记录，请开启监测后使用手机");return@button};val chosen=(P.sp(this).getStringSet("distractingApps",emptySet())?:emptySet()).toMutableSet();AlertDialog.Builder(this).setTitle("选择干扰应用").setMultiChoiceItems(pkgs.map{Signals.name(this,it)}.toTypedArray(),pkgs.map{it in chosen}.toBooleanArray()){_,i,v->if(v)chosen.add(pkgs[i])else chosen.remove(pkgs[i])}.setPositiveButton("保存"){_,_->P.sp(this).edit().putStringSet("distractingApps",chosen).apply();render()}.setNegativeButton("取消",null).show()}
 button("清除监测历史"){AlertDialog.Builder(this).setMessage("清除手机行为记录，保留手动时间记录？").setPositiveButton("清除"){_,_->val now=System.currentTimeMillis();P.sp(this).edit().putBoolean("usageOn",false).putBoolean("mediaOn",false).putBoolean("windowOn",false).putLong("usageSince",now).putLong("usageCursor",now).apply();SignalDb(this).use{it.clear()};render()}.setNegativeButton("取消",null).show()}
 val now=System.currentTimeMillis();val coverage=SignalDb(this).use{it.range(now-3600000,now)}.filter{it.kind=="mediaCoverage"};label("最近1小时媒体监测覆盖："+duration(Signals.union(coverage.map{it.start to it.end})),14f)
 button("重新连接媒体监测"){NotificationListenerService.requestRebind(ComponentName(this,MediaWatch::class.java));Toast.makeText(this,"已请求系统重新绑定",Toast.LENGTH_SHORT).show()}
 }
}
