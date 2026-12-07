using System.Net;
using System.Net.Sockets;
using System.Text;
using System.Text.Json;
using System.Security.Cryptography;
namespace TimeLog;
record BrowserSlice(DateTimeOffset Start,DateTimeOffset End,string Browser,string Site,string Tab);
sealed class BrowserBridge:IDisposable{
 readonly string path;readonly TcpListener listener=new(IPAddress.Loopback,17842);readonly CancellationTokenSource stop=new();readonly object gate=new();
 public string Token{get;}
 public volatile bool Paused;
 public string Status{get;private set;}="等待扩展连接";
 public BrowserBridge(string folder){
  path=Path.Combine(folder,"browser.jsonl");var secret=Path.Combine(folder,"browser-token.txt");
  Token=File.Exists(secret)?File.ReadAllText(secret).Trim():Convert.ToHexString(RandomNumberGenerator.GetBytes(24));
  File.WriteAllText(secret,Token);
  try{listener.Start(8);_=Run();}catch(SocketException){Status="端口 17842 无法监听";}
 }
 async Task Run(){while(!stop.IsCancellationRequested){try{using var client=await listener.AcceptTcpClientAsync(stop.Token);using var timeout=CancellationTokenSource.CreateLinkedTokenSource(stop.Token);timeout.CancelAfter(3000);await Handle(client,timeout.Token);}catch(OperationCanceledException){if(stop.IsCancellationRequested)break;}catch(Exception){if(stop.IsCancellationRequested)break;}}}
 static async Task<string> Line(Stream s,CancellationToken ct){var bytes=new List<byte>();var b=new byte[1];while(bytes.Count<4096){if(await s.ReadAsync(b.AsMemory(),ct)==0)throw new IOException();if(b[0]==10)return Encoding.ASCII.GetString(bytes.ToArray()).TrimEnd('\r');bytes.Add(b[0]);}throw new IOException();}
 async Task Handle(TcpClient c,CancellationToken ct){
  using var s=c.GetStream();var first=await Line(s,ct);var headers=new Dictionary<string,string>(StringComparer.OrdinalIgnoreCase);
  for(int j=0;j<32;j++){var line=await Line(s,ct);if(line.Length==0)break;int p=line.IndexOf(':');if(p>0)headers[line[..p]]=line[(p+1)..].Trim();}
  var status="403 Forbidden";
  if(first.StartsWith("POST /event HTTP/")&&headers.GetValueOrDefault("Host")=="127.0.0.1:17842"&&headers.GetValueOrDefault("X-TimeLog-Token")==Token&&int.TryParse(headers.GetValueOrDefault("Content-Length"),out int len)&&len>0&&len<=8192){
   var bytes=new byte[len];await s.ReadExactlyAsync(bytes.AsMemory(),ct);
   try{var w=JsonSerializer.Deserialize<BrowserSlice>(bytes,new JsonSerializerOptions{PropertyNameCaseInsensitive=true});var now=DateTimeOffset.UtcNow;
    if(w!=null&&(w.Browser is "msedge" or "chrome")&&w.Site!=null&&w.Tab!=null&&w.Site.Length<=512&&w.Tab.Length<=128&&w.Start>=now.AddMinutes(-2)&&w.End<=now.AddSeconds(3)&&w.End>w.Start&&(w.End-w.Start).TotalSeconds<=50){
     if(!Paused){lock(gate)File.AppendAllText(path,JsonSerializer.Serialize(w)+Environment.NewLine,Encoding.UTF8);Status="最近连接 "+DateTime.Now.ToString("HH:mm:ss");}
     status="204 No Content";
    }
   }catch(JsonException){}
  }
  var response=Encoding.ASCII.GetBytes("HTTP/1.1 "+status+"\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");await s.WriteAsync(response.AsMemory(),ct);
 }
 public List<BrowserSlice> Read(){var rows=new List<BrowserSlice>();lock(gate){if(!File.Exists(path))return rows;foreach(var l in File.ReadLines(path)){try{var w=JsonSerializer.Deserialize<BrowserSlice>(l);if(w!=null)rows.Add(w);}catch(JsonException){}}}return rows;}
 public void Dispose(){stop.Cancel();listener.Stop();}
}
