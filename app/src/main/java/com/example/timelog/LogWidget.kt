package com.example.timelog
import android.app.*
import android.appwidget.*
import android.content.*
import android.widget.RemoteViews
class LogWidget:AppWidgetProvider(){
 override fun onUpdate(c:Context,m:AppWidgetManager,ids:IntArray){refresh(c)}
 override fun onReceive(c:Context,i:Intent){super.onReceive(c,i);when(i.action){"com.example.timelog.WIDGET_RECORD"->{val gap=pending(c).firstOrNull();if(gap!=null){val tag=Db(c).use{(it.top(1)+P.tags(c)).first()};Db(c).use{it.write(gap.first,gap.second,tag,"")};refresh(c)}};"com.example.timelog.WIDGET_STOP"->{Timer.stop(c);refresh(c)}}}
 companion object{
 fun refresh(c:Context){val m=AppWidgetManager.getInstance(c);val ids=m.getAppWidgetIds(ComponentName(c,LogWidget::class.java));if(ids.isEmpty())return;val v=RemoteViews(c.packageName,R.layout.log_widget);val gaps=pending(c);val tag=Db(c).use{(it.top(1)+P.tags(c)).first()};v.setTextViewText(R.id.widget_title,"TimeLog · 待补记 "+gaps.size);v.setTextViewText(R.id.widget_record,"记录 "+tag);v.setTextViewText(R.id.widget_timer,if(Timer.start(c)==0L)"开始计时 / 更多" else "结束 "+Timer.tag(c));v.setOnClickPendingIntent(R.id.widget_record,PendingIntent.getBroadcast(c,41,Intent(c,LogWidget::class.java).setAction("com.example.timelog.WIDGET_RECORD"),Sched.F));v.setOnClickPendingIntent(R.id.widget_open,PendingIntent.getActivity(c,42,Intent(c,QuickActivity::class.java),Sched.F));v.setOnClickPendingIntent(R.id.widget_timer,if(Timer.start(c)==0L)PendingIntent.getActivity(c,43,Intent(c,QuickActivity::class.java),Sched.F)else PendingIntent.getBroadcast(c,44,Intent(c,LogWidget::class.java).setAction("com.example.timelog.WIDGET_STOP"),Sched.F));m.updateAppWidget(ids,v)}
 }
}
