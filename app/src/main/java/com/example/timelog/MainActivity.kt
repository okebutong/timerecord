package com.example.timelog
import android.app.*
import android.content.*
import android.os.*
import android.provider.Settings
import android.net.Uri
import android.widget.*
import android.view.View
import java.util.*
open class Screen:Activity(){
 lateinit var root:LinearLayout
 fun page(title:String){Ui.background(this);root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(32,24,32,32)};setContentView(ScrollView(this).apply{addView(root)});label(title,28f)}
 fun label(s:String,size:Float=16f){root.addView(Ui.label(this,s,size))}
 fun button(s:String,action:()->Unit){root.addView(Ui.chip(this,s,0xFFE5EBE8.toInt(),action),LinearLayout.LayoutParams(-1,-2).apply{topMargin=8;bottomMargin=8})}
 fun choose(a:Long,b:Long,timer:Boolean=false,replace:Boolean=false,done:()->Unit={}){
 val groups=P.tags(this);AlertDialog.Builder(this).setTitle("一级分类").setItems(groups.toTypedArray()){_,idx->
 val group=groups[idx];val subs=P.sp(this).getString("sub:"+group,"")!!.split(",","，").map{it.trim()}.filter{it.isNotEmpty()}.distinct()
 val options=listOf("仅 "+group)+subs
 AlertDialog.Builder(this).setTitle("二级分类").setItems(options.toTypedArray()){_,j->
 val tag=if(j==0)group else group+"/"+options[j];val box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(24,8,24,8)}
 val input=EditText(this).apply{hint="任务名称（可选）";setSingleLine()};box.addView(input)
 Db(this).use{it.tasks(tag)}.forEach{task->box.addView(Ui.chip(this,task,0xFFE5EBE8.toInt()){input.setText(task)})}
 AlertDialog.Builder(this).setTitle(tag).setView(box).setNegativeButton("取消",null).setPositiveButton(if(timer)"开始计时" else "保存"){_,_->if(timer)Timer.begin(this,tag,input.text.toString().trim())else Db(this).use{it.write(a,b,tag,input.text.toString().trim(),replace)};LogWidget.refresh(this);done()}.show()
 }.show()
 }.show()
 }
 fun timeRange(day:Int,done:()->Unit){TimePickerDialog(this,{_,h,m->val a=dayStart(day)+(h*60+m)*MIN;TimePickerDialog(this,{_,h2,m2->val b=dayStart(day)+(h2*60+m2)*MIN;if(b>a&&b<=minute(System.currentTimeMillis()))choose(a,b,replace=true,done=done)else Toast.makeText(this,"结束时间须晚于开始且不超过现在",Toast.LENGTH_LONG).show()},h,m,true).show()},8,0,true).show()}
}
class MainActivity:Screen(){
 var day=0
 override fun onCreate(b:Bundle?){super.onCreate(b);if(Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0)requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"),1);Sched.schedule(this)}
 override fun onResume(){super.onResume();render()}
 fun render(){page("TimeLog · 时间记录");label(stamp(System.currentTimeMillis()))
 val start=Timer.start(this);button(if(start==0L)"开始主动计时" else "结束计时 · "+Timer.tag(this)+" · "+hhmm(start)){if(start==0L)choose(0,0,true){render()}else{Timer.stop(this);render()}}
 val gaps=pending(this);button("待补记 "+gaps.size+" 个时段"){startActivity(Intent(this,QuickActivity::class.java))}
 button("连续时段补记 / 修改"){timeRange(day){render()}}
 button("时间统计与报告"){startActivity(Intent(this,StatsActivity::class.java))}
 button("手机行为监测"){startActivity(Intent(this,MonitorActivity::class.java))}
 button("设置"){settings()}
 val nav=LinearLayout(this);listOf("前一天","今天","后一天").forEachIndexed{i,s->nav.addView(Ui.chip(this,s,0xFFE5EBE8.toInt()){day=when(i){0->day-1;1->0;else->minOf(0,day+1)};render()},LinearLayout.LayoutParams(0,-2,1f))};root.addView(nav)
 val a=dayStart(day);val b=minOf(dayStart(day+1),minute(System.currentTimeMillis()));label(stamp(a)+" 的记录",20f)
 Db(this).use{db->db.range(a,b).forEach{r->button(hhmm(maxOf(a,r.slot))+" 至 "+hhmm(minOf(b,r.end))+"  "+r.tag+"  "+r.note){choose(r.slot,r.end,replace=true){render()}}};val missing=db.gaps(a,b).sumOf{(it.second-it.first)/MIN};label("全天未记录 "+missing+" 分钟（包含免打扰时段）")}
 }
 fun settings(){page("设置");button("提醒间隔："+P.interval(this)+" 分钟"){val opts=arrayOf("15","30","60");AlertDialog.Builder(this).setTitle("提醒间隔").setItems(opts){_,i->P.sp(this).edit().putInt("interval",opts[i].toInt()).apply();Sched.schedule(this);settings()}.show()}
 button("一级分类"){val e=EditText(this).apply{setText(P.tags(this@MainActivity).joinToString(","))};AlertDialog.Builder(this).setTitle("逗号分隔分类").setView(e).setPositiveButton("保存"){_,_->P.setTags(this,e.text.toString());settings()}.setNegativeButton("取消",null).show()}
 P.tags(this).forEach{tag->button("二级分类 · "+tag){val e=EditText(this).apply{setText(P.sp(this@MainActivity).getString("sub:"+tag,""))};AlertDialog.Builder(this).setTitle("逗号分隔二级分类").setView(e).setPositiveButton("保存"){_,_->P.sp(this).edit().putString("sub:"+tag,e.text.toString()).apply();settings()}.setNegativeButton("取消",null).show()}}
 button("免打扰时间"){TimePickerDialog(this,{_,h,m->TimePickerDialog(this,{_,h2,m2->P.setQ(this,h*60+m,h2*60+m2);settings()},P.qe(this)/60,P.qe(this)%60,true).show()},P.qs(this)/60,P.qs(this)%60,true).show()}
 if(Build.VERSION.SDK_INT>=31)button("允许精确定时提醒"){startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:"+packageName)))}
 button("返回"){render()}
 }
}
class QuickActivity:Screen(){
 override fun onCreate(b:Bundle?){super.onCreate(b);render()}
 fun render(){page("快捷记录");val a=intent.getLongExtra("a",0);val b=intent.getLongExtra("b",0);val gaps=pending(this);if(a>0&&b>a)button("通知时段 "+stamp(a)+" 至 "+stamp(b)){choose(a,b){finish()}}
 gaps.take(96).forEach{(s,e)->button(stamp(s)+" 至 "+hhmm(e)){choose(s,e){render()}}}
 if(gaps.isEmpty())label("没有待补记时段");button("批量补记今天"){timeRange(0){render()}}
 button(if(Timer.start(this)==0L)"开始计时" else "结束 "+Timer.tag(this)){if(Timer.start(this)==0L)choose(0,0,true){finish()}else{Timer.stop(this);finish()}}
 }
}
