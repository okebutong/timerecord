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
 fun page(title:String){Ui.background(this);val frame=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setBackgroundColor(0xFFF3F4F4.toInt())};val heading=Ui.label(this,title,22f,Ui.INK,true).apply{setPadding(Ui.dp(this@Screen,20),Ui.dp(this@Screen,18),Ui.dp(this@Screen,20),Ui.dp(this@Screen,14));setBackgroundColor(0xFFFFFFFF.toInt())};frame.addView(heading);root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(Ui.dp(this@Screen,16),Ui.dp(this@Screen,12),Ui.dp(this@Screen,16),Ui.dp(this@Screen,20))};frame.addView(ScrollView(this).apply{addView(root)},LinearLayout.LayoutParams(-1,0,1f));if(this is MainActivity){val nav=LinearLayout(this).apply{setBackgroundColor(0xFFFFFFFF.toInt());setPadding(0,Ui.dp(this@Screen,6),0,Ui.dp(this@Screen,6))};listOf("记录","时间轴","统计","我的").forEachIndexed{i,t->val v=Ui.label(this, listOf("◷","≡","▥","○")[i]+"\n"+t,14f,if(tab==i)0xFF25865C.toInt() else Ui.INK2,tab==i).apply{gravity=android.view.Gravity.CENTER;setPadding(0,Ui.dp(this@Screen,5),0,Ui.dp(this@Screen,5));setOnClickListener{tab=i;render()}};nav.addView(v,LinearLayout.LayoutParams(0,-2,1f))};frame.addView(nav)};setContentView(frame)}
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
 var tab=0
 var mode=0
 var filter=0
 var periodOffset=0
 var category="全部"
 override fun onCreate(b:Bundle?){super.onCreate(b);tab=intent.getIntExtra("tab",0);if(Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0)requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"),1);Sched.schedule(this)}
 override fun onResume(){super.onResume();render()}
 fun render(){when(tab){
 0->recordPage()
 1->timelinePage()
 2->statsPage()
 else->profilePage()
 }}
 fun recordPage(){page("时间记录");label(java.text.SimpleDateFormat("MM月dd日 EEEE",Locale.CHINA).format(Date()),16f)
 val start=Timer.start(this);val today=Db(this).use{it.range(dayStart(0),System.currentTimeMillis())};label("今日已记录",14f);label(duration(today.sumOf{minOf(System.currentTimeMillis(),it.end)-maxOf(dayStart(0),it.slot)}),32f)
 button(if(start==0L)"开始主动计时" else "结束计时 · "+Timer.tag(this)+" · "+hhmm(start)){if(start==0L)choose(0,0,true){render()}else{Timer.stop(this);render()}}
 button("待补记 "+pending(this).size+" 个时段"){startActivity(Intent(this,QuickActivity::class.java))}
 button("连续时段补记"){timeRange(0){render()}}
 label("常用活动",18f);Db(this).use{(it.top(4)+P.tags(this)).distinct().take(6)}.forEach{tag->button(tag){val g=pending(this).firstOrNull();if(g==null)choose(0,0,true){render()}else{Db(this).use{it.write(g.first,g.second,tag,"")};LogWidget.refresh(this);render()}}}
 }
 fun segment(options:List<String>,selected:Int,action:(Int)->Unit){val row=LinearLayout(this);options.forEachIndexed{i,t->row.addView(Ui.chip(this,t,if(i==selected)0xFFD3E8DA.toInt() else 0xFFFFFFFF.toInt()){action(i)},LinearLayout.LayoutParams(0,-2,1f).apply{setMargins(2,2,2,8)})};root.addView(row)}
 fun entry(title:String,sub:String,value:String,click:(()->Unit)?=null){val row=LinearLayout(this).apply{gravity=android.view.Gravity.CENTER_VERTICAL;setPadding(Ui.dp(this@MainActivity,14),Ui.dp(this@MainActivity,12),Ui.dp(this@MainActivity,14),Ui.dp(this@MainActivity,12));background=Ui.glass(this@MainActivity,8)};val left=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;addView(Ui.label(this@MainActivity,title,16f,Ui.INK,true));if(sub.isNotEmpty())addView(Ui.label(this@MainActivity,sub,13f,Ui.INK2))};row.addView(left,LinearLayout.LayoutParams(0,-2,1f));row.addView(Ui.label(this,value,14f,0xFF287C59.toInt()));if(click!=null)row.setOnClickListener{click()};root.addView(row,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=Ui.dp(this@MainActivity,4)})}
 fun dateNav(title:String,move:(Int)->Unit){val row=LinearLayout(this).apply{gravity=android.view.Gravity.CENTER_VERTICAL};row.addView(Ui.chip(this,"‹",0xFFFFFFFF.toInt()){move(-1)});row.addView(Ui.label(this,title,16f,Ui.INK,true).apply{gravity=android.view.Gravity.CENTER},LinearLayout.LayoutParams(0,-2,1f));row.addView(Ui.chip(this,"›",0xFFFFFFFF.toInt()){move(1)});root.addView(row)}
 fun timelinePage(){page("时间轴");Signals.collect(this);dateNav(java.text.SimpleDateFormat("yyyy年MM月dd日",Locale.CHINA).format(Date(dayStart(day)))){day=minOf(0,day+it);render()};segment(listOf("活动","前台软件","后台音乐"),filter){filter=it;render()};val a=dayStart(day);val b=minOf(dayStart(day+1),System.currentTimeMillis())
 if(filter==0){val rows=Db(this).use{it.range(a,b)};if(rows.isEmpty())label("暂无活动记录");rows.forEach{r->entry(r.tag,hhmm(maxOf(a,r.slot))+" 至 "+hhmm(minOf(b,r.end))+"  "+r.note,duration(minOf(b,r.end)-maxOf(a,r.slot))){choose(r.slot,r.end,replace=true){render()}}};button("补记此日"){timeRange(day){render()}}}
 else {val kind=if(filter==1)"app" else "audio";val rows=Signals.merged(SignalDb(this).use{it.range(a,b)}.filter{it.kind==kind});if(rows.isEmpty())label("暂无已识别记录");rows.forEach{r->entry(Signals.name(this,r.pkg),hhmm(r.start)+" 至 "+hhmm(r.end),duration(r.end-r.start))};if(filter==2)label("仅显示已识别媒体播放，可能包含视频音频。",13f)}
 }
 fun statsPage(){page("统计");Signals.collect(this);segment(listOf("日","周","月"),mode){mode=it;periodOffset=0;render()};val (a,b)=period(mode,periodOffset);dateNav(stamp(a)+" 至 "+stamp(b)){periodOffset=minOf(0,periodOffset+it);render()};val rows=SignalDb(this).use{it.range(a,b)};val manual=Db(this).use{it.range(a,b)}
 val app=rows.filter{it.kind=="app"};val audio=rows.filter{it.kind=="audio"}
 entry("前台软件","",duration(Signals.union(app.map{it.start to it.end})));entry("后台媒体（已识别）","",duration(Signals.union(audio.map{it.start to it.end})));entry("手动活动","",duration(manual.sumOf{minOf(b,it.end)-maxOf(a,it.slot)}))
 val coverage=Signals.union(rows.filter{it.kind=="mediaCoverage"}.map{it.start to it.end});if(coverage<(b-a)/2)label("媒体监测覆盖不足，播放时长可能漏记。",13f)
 button("分类："+category){val choices=(listOf("全部")+app.map{appCategory(this,it.pkg)}).distinct();AlertDialog.Builder(this).setTitle("筛选应用分类").setItems(choices.toTypedArray()){_,i->category=choices[i];render()}.show()}
 label("前台应用",18f);val groups=app.groupBy{it.pkg}.mapValues{(_,v)->Signals.union(v.map{it.start to it.end})}.entries.sortedByDescending{it.value};groups.filter{category=="全部"||appCategory(this,it.key)==category}.forEach{(pkg,ms)->entry(Signals.name(this,pkg),appCategory(this,pkg),duration(ms)){val v=Signals.merged(app.filter{it.pkg==pkg});AlertDialog.Builder(this).setTitle(Signals.name(this,pkg)).setItems(v.map{stamp(it.start)+" 至 "+stamp(it.end)+"  "+duration(it.end-it.start)}.toTypedArray(),null).setPositiveButton("关闭",null).show()}}
 label("后台媒体",18f);audio.groupBy{it.pkg}.forEach{(pkg,v)->entry(Signals.name(this,pkg),"媒体播放",duration(Signals.union(v.map{it.start to it.end})))}
 label("活动分类",18f);manual.groupBy{it.tag}.entries.sortedByDescending{(_,v)->v.sumOf{minOf(b,it.end)-maxOf(a,it.slot)}}.forEach{(tag,v)->entry(tag,"",duration(v.sumOf{minOf(b,it.end)-maxOf(a,it.slot)}))}
 button("分享 Markdown 文件"){shareReport(this,report(this,a,b),"TimeLog-"+java.text.SimpleDateFormat("yyyyMMdd",Locale.ROOT).format(Date(a))+"-"+mode+".md")}
 }
 fun profilePage(){page("我的");entry("手机行为监测","权限与音乐监测状态","›"){startActivity(Intent(this,MonitorActivity::class.java))};entry("应用分类","自定义应用归属","›"){appSettings()};entry("记录设置","活动分类、提醒、免打扰","›"){settings()};entry("历史周报","分享 Markdown 文件","›"){weekReports()}}
 fun appSettings(){page("应用分类");val apps=SignalDb(this).use{it.range(dayStart(-90),System.currentTimeMillis())}.filter{it.kind=="app"}.map{it.pkg}.distinct().sortedBy{Signals.name(this,it)};apps.forEach{pkg->entry(Signals.name(this,pkg),pkg,appCategory(this,pkg)){val choices=listOf("学习","工作","社交","娱乐","购物","生活","工具","未分类");AlertDialog.Builder(this).setTitle("应用分类").setItems(choices.toTypedArray()){_,i->P.sp(this).edit().putString("appCategory:"+pkg,choices[i]).apply();appSettings()}.show()}};button("返回"){render()}}
 fun weekReports(){page("历史周报");java.io.File(filesDir,".").listFiles()?.filter{it.name.startsWith("week_")&&it.extension=="md"}?.sortedByDescending{it.name}?.forEach{f->button(f.name){shareReport(this,f.readText(),f.name)}};button("返回"){render()}}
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
