package com.example.timelog
import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.app.KeyguardManager
import android.content.*
import android.os.*
class WindowWatch:AccessibilityService(){
 companion object { @Volatile var connected=false }
 private val handler=Handler(Looper.getMainLooper())
 private var pkg=""
 private var last=0L
 private var enabledBefore=false
 private fun allowed()=P.sp(this).getBoolean("windowOn",false)
 private fun unlocked()=getSystemService(PowerManager::class.java).isInteractive&&!getSystemService(KeyguardManager::class.java).isKeyguardLocked
 private fun flush(now:Long){
 val enabled=allowed()
 if(enabled&&enabledBefore&&pkg.isNotEmpty()&&last>0&&now-last in 1..15000L&&unlocked()){
 SignalDb(this).use{it.add("windowApp",pkg,last,now)}
 }
 if(!enabled||!enabledBefore||!unlocked())pkg=""
 enabledBefore=enabled;last=now
 }
 private val tick=object:Runnable{override fun run(){flush(System.currentTimeMillis());handler.postDelayed(this,5000)}}
 private val screen=object:BroadcastReceiver(){override fun onReceive(c:Context,i:Intent){pkg="";last=System.currentTimeMillis()}}
 override fun onServiceConnected(){super.onServiceConnected();connected=true;last=System.currentTimeMillis();enabledBefore=allowed();registerReceiver(screen,IntentFilter().apply{addAction(Intent.ACTION_SCREEN_OFF);addAction(Intent.ACTION_SCREEN_ON);addAction(Intent.ACTION_USER_PRESENT)});handler.removeCallbacks(tick);handler.post(tick)}
 override fun onAccessibilityEvent(event:AccessibilityEvent?){
 if(event?.eventType!=AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)return
 val now=System.currentTimeMillis();flush(now);if(!allowed()||!unlocked())return
 val p=event.packageName?.toString().orEmpty()
 val cls=event.className?.toString().orEmpty()
 // Ignore transient view announcements, keyboard panels, and system overlays.
 if(p.isEmpty()||cls.startsWith("android.widget.")||cls.startsWith("android.view.")||p.contains("inputmethod")||p=="com.android.systemui")return
 pkg=p;last=now
 }
 override fun onInterrupt(){pkg="";last=0}
 override fun onDestroy(){connected=false;handler.removeCallbacks(tick);try{unregisterReceiver(screen)}catch(_:IllegalArgumentException){};pkg="";super.onDestroy()}
}
