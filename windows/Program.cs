using System.Diagnostics;
using System.Runtime.InteropServices;
using System.Text.Json;
using System.Text;
using Microsoft.Win32;
using System.Windows.Forms;
using System.Drawing;

namespace TimeLog;
static class Program {
 [STAThread] static void Main() {
  using var mutex = new Mutex(true, @"Local\TimeLog.Windows", out bool first);
  if(!first) return;
  ApplicationConfiguration.Initialize();
  Application.Run(new Tracker());
 }
}
record Slice(DateTimeOffset Start, DateTimeOffset End, string App, string State);
sealed class Config {
 public int DefaultMinutes {get;set;}=3;
 public Dictionary<string,int> Thresholds {get;set;}=new(StringComparer.OrdinalIgnoreCase) {
  ["WeChat"]=3,["Weixin"]=3,["QQ"]=3,["Code"]=3,["qtcreator"]=3,["chrome"]=5,["msedge"]=5,["Obsidian"]=5,["WINWORD"]=10,["Acrobat"]=10,["AcroRd32"]=10,["SumatraPDF"]=10
 };
}
static class Native {
 [StructLayout(LayoutKind.Sequential)] struct LASTINPUTINFO {public uint cbSize,dwTime;}
 [DllImport("user32.dll")] static extern IntPtr GetForegroundWindow();
 [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr h,out uint pid);
 [DllImport("user32.dll")] static extern bool GetLastInputInfo(ref LASTINPUTINFO info);
 public static string Foreground(){
  var h=GetForegroundWindow();if(h==IntPtr.Zero)return "";
  GetWindowThreadProcessId(h,out uint pid);try{using var p=Process.GetProcessById((int)pid);return p.ProcessName;}catch{return "";}
 }
 public static double IdleSeconds(){
  var i=new LASTINPUTINFO{cbSize=(uint)Marshal.SizeOf<LASTINPUTINFO>()};
  return GetLastInputInfo(ref i)?unchecked((uint)Environment.TickCount-i.dwTime)/1000.0:double.NaN;
 }
}
sealed class Tracker:ApplicationContext {
 readonly string folder=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"TimeLog");
 string ConfigPath=>Path.Combine(folder,"settings.json");
 string LogPath=>Path.Combine(folder,"windows.jsonl");
 Config config=new();
 readonly NotifyIcon tray;
 readonly System.Windows.Forms.Timer timer=new(){Interval=1000};
 readonly Control dispatcher=new();
 readonly List<Slice> pending=new();
 DateTimeOffset previous=DateTimeOffset.UtcNow;
 DateTimeOffset? idleStart=null;
 string previousApp="";
 string previousState="unknown";
 bool locked=false,suspended=false,paused=false;
 long lastTick=Stopwatch.GetTimestamp();
 Form? window;
 public Tracker(){
  Directory.CreateDirectory(folder);
  try{config=JsonSerializer.Deserialize<Config>(File.ReadAllText(ConfigPath))??new();}catch{}
  config.Thresholds=new Dictionary<string,int>(config.Thresholds,StringComparer.OrdinalIgnoreCase);
  _=dispatcher.Handle;
  var menu=new ContextMenuStrip();
  menu.Items.Add("统计与设置",null,(_,_)=>ShowWindow());
  menu.Items.Add("暂停 / 恢复记录",null,(_,_)=>{Tick();paused=!paused;Reset();tray.Text=paused?"TimeLog 已暂停":"TimeLog 正在记录";});
  menu.Items.Add("导出 JSON",null,(_,_)=>Export(false));
  menu.Items.Add("导出 Markdown",null,(_,_)=>Export(true));
  menu.Items.Add("打开数据目录",null,(_,_)=>Process.Start(new ProcessStartInfo(folder){UseShellExecute=true}));
  menu.Items.Add("退出",null,(_,_)=>ExitThread());
  tray=new NotifyIcon{Icon=SystemIcons.Application,Visible=true,Text="TimeLog 正在记录",ContextMenuStrip=menu};
  tray.DoubleClick+=(_,_)=>ShowWindow();
  SystemEvents.SessionSwitch+=SessionSwitch;
  SystemEvents.PowerModeChanged+=PowerChanged;
  timer.Tick+=(_,_)=>Tick();Reset();timer.Start();
 }
 void Dispatch(Action a){if(!dispatcher.IsDisposed)try{dispatcher.BeginInvoke(a);}catch(InvalidOperationException){}}
 void SessionSwitch(object sender,SessionSwitchEventArgs e)=>Dispatch(()=>{
  if(e.Reason==SessionSwitchReason.SessionLock||e.Reason==SessionSwitchReason.SessionLogoff||e.Reason==SessionSwitchReason.RemoteDisconnect){Tick();locked=true;Reset();}
  if(e.Reason==SessionSwitchReason.SessionUnlock||e.Reason==SessionSwitchReason.SessionLogon||e.Reason==SessionSwitchReason.RemoteConnect){locked=false;Reset();}
 });
 void PowerChanged(object sender,PowerModeChangedEventArgs e)=>Dispatch(()=>{
  if(e.Mode==PowerModes.Suspend){Tick();suspended=true;Reset();}
  if(e.Mode==PowerModes.Resume){suspended=false;Reset();}
 });
 int Threshold(string app)=>Math.Clamp(config.Thresholds.TryGetValue(app,out int n)?n:config.DefaultMinutes,1,120);
 void Reset(){FlushPending(false);previous=DateTimeOffset.UtcNow;lastTick=Stopwatch.GetTimestamp();previousApp=Native.Foreground();previousState=locked?"locked":suspended?"suspended":paused?"paused":previousApp.Length==0?"unknown":"active";idleStart=null;}
 void Write(Slice s){
  if(s.End<=s.Start)return;
  try{File.AppendAllText(LogPath,JsonSerializer.Serialize(s)+Environment.NewLine,Encoding.UTF8);}
  catch(Exception){timer.Stop();tray.Text="TimeLog 写入失败，记录已停止";tray.ShowBalloonTip(3000,"TimeLog","数据写入失败，请检查磁盘空间和权限。",ToolTipIcon.Error);}
 }
 void FlushPending(bool idle){foreach(var s in pending)Write(s with{State=idle?"idle":"active"});pending.Clear();idleStart=null;}
 void Tick(){
  var now=DateTimeOffset.UtcNow;var tick=Stopwatch.GetTimestamp();var elapsed=Stopwatch.GetElapsedTime(lastTick,tick).TotalSeconds;
  var app=Native.Foreground();var idle=Native.IdleSeconds();
  if(elapsed>4||now<previous||Math.Abs((now-previous).TotalSeconds-elapsed)>3){
   FlushPending(false);if(now>previous)Write(new(previous,now,"","unknown"));Reset();return;
  }
  if(locked||suspended||paused||previousState!="active"||double.IsNaN(idle)){
   FlushPending(false);Write(new(previous,now,"",locked?"locked":suspended?"suspended":paused?"paused":"unknown"));
  }else{
   // Keep unconfirmed inactivity in memory until input resumes or the threshold is reached.
   var input=now-TimeSpan.FromSeconds(Math.Max(0,idle));
   if(idleStart.HasValue&&input>idleStart.Value.AddSeconds(1.1))FlushPending(false);
   if(input>previous){FlushPending(false);Write(new(previous,input<now?input:now,previousApp,"active"));}
   var start=input>previous?input:previous;
   if(start<now){
    idleStart??=input;
    pending.Add(new(start,now,previousApp,"active"));
    // Classify each pending segment by its own application's threshold.
    var resolved=pending.Where(x=>(now-idleStart.Value).TotalMinutes>=Threshold(x.App)).ToList();
    foreach(var s in resolved){Write(s with{State="idle"});pending.Remove(s);}
   }
  }
  previous=now;lastTick=tick;previousApp=app;previousState=locked?"locked":suspended?"suspended":paused?"paused":app.Length==0?"unknown":"active";
 }
 List<Slice> Read(){
  var result=new List<Slice>();if(!File.Exists(LogPath))return result;
  foreach(var line in File.ReadLines(LogPath)){try{var s=JsonSerializer.Deserialize<Slice>(line);if(s!=null)result.Add(s);}catch(JsonException){}}
  return result;
 }
 string Report(int days){
  var now=DateTimeOffset.Now;var start=new DateTimeOffset(now.Date.AddDays(1-days),TimeZoneInfo.Local.GetUtcOffset(now.Date.AddDays(1-days)));
  var rows=Read().Where(x=>x.End>start&&x.Start<now).Select(x=>x with{Start=x.Start<start?start:x.Start,End=x.End>now?now:x.End}).ToList();
  double Seconds(IEnumerable<Slice> xs)=>xs.Sum(x=>(x.End-x.Start).TotalSeconds);
  string F(double seconds)=>TimeSpan.FromSeconds(Math.Max(0,seconds)).ToString(@"d\.hh\:mm\:ss");
  var sb=new StringBuilder();sb.AppendLine("# Windows 使用统计");sb.AppendLine($"{start:yyyy-MM-dd HH:mm} 至 {now:yyyy-MM-dd HH:mm}");sb.AppendLine("格式：天.小时:分钟:秒");
  sb.AppendLine($"有效使用：{F(Seconds(rows.Where(x=>x.State=="active")))}");
  sb.AppendLine($"疑似空闲：{F(Seconds(rows.Where(x=>x.State=="idle")))}");
  sb.AppendLine($"未决空闲（尚未达到阈值）：{F(Seconds(pending))}");
  sb.AppendLine($"锁屏/暂停/监测中断等：{F(Seconds(rows.Where(x=>x.State!="active"&&x.State!="idle")))}");
  sb.AppendLine($"未覆盖时间：{F((now-start).TotalSeconds-Seconds(rows)-Seconds(pending.Where(x=>x.End>start)))}");
  sb.AppendLine();sb.AppendLine("| 软件 | 有效使用 | 疑似空闲 |");sb.AppendLine("| --- | ---: | ---: |");
  foreach(var g in rows.Where(x=>x.App.Length>0).GroupBy(x=>x.App,StringComparer.OrdinalIgnoreCase).OrderByDescending(g=>Seconds(g.Where(x=>x.State=="active"))))
   sb.AppendLine($"| {g.Key.Replace("|"," ")} | {F(Seconds(g.Where(x=>x.State=="active")))} | {F(Seconds(g.Where(x=>x.State=="idle")))} |");
  return sb.ToString();
 }
 void Export(bool markdown){
  using var dialog=new SaveFileDialog{Filter=markdown?"Markdown|*.md":"JSON|*.json",FileName=markdown?"TimeLog-Windows.md":"TimeLog-Windows.json"};
  if(dialog.ShowDialog()!=DialogResult.OK)return;
  try{File.WriteAllText(dialog.FileName,markdown?Report(7):JsonSerializer.Serialize(new{device="windows",intervals=Read()},new JsonSerializerOptions{WriteIndented=true}));}catch(Exception e){MessageBox.Show(e.Message);}
 }
 void Save(){File.WriteAllText(ConfigPath,JsonSerializer.Serialize(config,new JsonSerializerOptions{WriteIndented=true}));}
 void ShowWindow(){
  if(window!=null&&!window.IsDisposed){window.Activate();return;}
  window=new Form{Text="TimeLog Windows",Width=820,Height=660,StartPosition=FormStartPosition.CenterScreen};
  var tabs=new TabControl{Dock=DockStyle.Fill};window.Controls.Add(tabs);
  var stats=new TabPage("使用统计");var settings=new TabPage("空闲规则");tabs.TabPages.Add(stats);tabs.TabPages.Add(settings);
  var report=new TextBox{Multiline=true,ReadOnly=true,ScrollBars=ScrollBars.Both,Dock=DockStyle.Fill,Font=new Font("Microsoft YaHei UI",11),WordWrap=false};
  var top=new FlowLayoutPanel{Dock=DockStyle.Top,Height=44};
  foreach(var n in new[]{1,7,30}){var btn=new Button{Text=n==1?"今天":n+"天",AutoSize=true};btn.Click+=(_,_)=>report.Text=Report(n);top.Controls.Add(btn);}
  stats.Controls.Add(report);stats.Controls.Add(top);report.Text=Report(1);
  var grid=new DataGridView{Dock=DockStyle.Fill,AutoSizeColumnsMode=DataGridViewAutoSizeColumnsMode.Fill,AllowUserToAddRows=true};
  grid.Columns.Add("app","软件进程名称（不含.exe）");grid.Columns.Add("minutes","空闲阈值（分钟）");
  foreach(var app in config.Thresholds.Keys.Concat(Read().Select(x=>x.App)).Where(x=>x.Length>0).Distinct(StringComparer.OrdinalIgnoreCase).OrderBy(x=>x))grid.Rows.Add(app,Threshold(app));
  var controls=new FlowLayoutPanel{Dock=DockStyle.Top,Height=85};
  var def=new NumericUpDown{Minimum=1,Maximum=120,Value=Math.Clamp(config.DefaultMinutes,1,120)};
  controls.Controls.Add(new Label{Text="默认空闲阈值",AutoSize=true});controls.Controls.Add(def);
  var save=new Button{Text="保存规则",AutoSize=true};controls.Controls.Add(save);
  save.Click+=(_,_)=>{grid.EndEdit();var next=new Dictionary<string,int>(StringComparer.OrdinalIgnoreCase);foreach(DataGridViewRow row in grid.Rows){if(row.IsNewRow)continue;var app=Convert.ToString(row.Cells[0].Value)?.Trim();if(string.IsNullOrWhiteSpace(app))continue;if(!int.TryParse(Convert.ToString(row.Cells[1].Value),out int n)||n<1||n>120){MessageBox.Show("阈值必须为1至120分钟");return;}next[Path.GetFileNameWithoutExtension(app)]=n;}config.DefaultMinutes=(int)def.Value;config.Thresholds=next;try{Save();MessageBox.Show("已保存，规则用于后续采集。");}catch(Exception e){MessageBox.Show(e.Message);}};
  var auto=new CheckBox{Text="登录 Windows 后自动启动",AutoSize=true};
  using(var key=Registry.CurrentUser.OpenSubKey(@"Software\Microsoft\Windows\CurrentVersion\Run"))auto.Checked=key?.GetValue("TimeLog.Windows")!=null;
  auto.CheckedChanged+=(_,_)=>{try{using var key=Registry.CurrentUser.CreateSubKey(@"Software\Microsoft\Windows\CurrentVersion\Run");if(auto.Checked)key.SetValue("TimeLog.Windows","\""+Application.ExecutablePath+"\"");else key.DeleteValue("TimeLog.Windows",false);}catch(Exception e){MessageBox.Show(e.Message);}};
  controls.Controls.Add(auto);settings.Controls.Add(grid);settings.Controls.Add(controls);
  window.Show();
 }
 protected override void ExitThreadCore(){timer.Stop();Tick();foreach(var s in pending)Write(s with{State="unknown",App=""});pending.Clear();SystemEvents.SessionSwitch-=SessionSwitch;SystemEvents.PowerModeChanged-=PowerChanged;tray.Visible=false;tray.Dispose();dispatcher.Dispose();base.ExitThreadCore();}
}
