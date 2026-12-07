let queue=Promise.resolve();
function schedule(){queue=queue.then(sample).catch(()=>{});}
async function sample(){
 const cfg=await chrome.storage.local.get(["token","browser","titles","instance"]);
 if(!cfg.token||!cfg.browser){await chrome.storage.session.remove("previous");return;}
 if(!cfg.instance){cfg.instance=crypto.randomUUID();await chrome.storage.local.set({instance:cfg.instance});}
 const now=Date.now();const {previous}=await chrome.storage.session.get("previous");
 let next=null;
 try{
  const win=await chrome.windows.getLastFocused();
  if(win.focused&&!win.incognito){
   const [tab]=await chrome.tabs.query({active:true,windowId:win.id});
   if(tab?.url&&!tab.incognito){const u=new URL(tab.url);if(u.protocol==="http:"||u.protocol==="https:"){
    next={start:now,browser:cfg.browser,site:u.hostname+(cfg.titles&&tab.title?" · "+tab.title.slice(0,180):""),tab:cfg.instance.slice(0,8)+":"+tab.id};
   }}
  }
 }catch{}
 await chrome.storage.session.set({previous:next});
 if(previous&&now>previous.start&&now-previous.start<=50000&&previous.browser===cfg.browser){
  try{await fetch("http://127.0.0.1:17842/event",{method:"POST",headers:{"Content-Type":"application/json","X-TimeLog-Token":cfg.token},body:JSON.stringify({...previous,start:new Date(previous.start).toISOString(),end:new Date(now).toISOString()}),signal:AbortSignal.timeout(2500)});}catch{}
 }
}
chrome.tabs.onActivated.addListener(schedule);
chrome.tabs.onUpdated.addListener((id,change,tab)=>{if(tab.active&&(change.url||change.title||change.status==="complete"))schedule();});
chrome.tabs.onRemoved.addListener(schedule);
chrome.windows.onFocusChanged.addListener(schedule);
chrome.alarms.onAlarm.addListener(a=>{if(a.name==="tick")schedule();});
chrome.runtime.onStartup.addListener(()=>{chrome.alarms.create("tick",{periodInMinutes:0.5});schedule();});
chrome.runtime.onInstalled.addListener(()=>{chrome.alarms.create("tick",{periodInMinutes:0.5});schedule();});
chrome.storage.onChanged.addListener((changes,area)=>{if(area==="local"&&(changes.token||changes.browser||changes.titles)){queue=queue.then(()=>chrome.storage.session.remove("previous")).then(sample).catch(()=>{});}});
chrome.alarms.get("tick").then(a=>{if(!a)chrome.alarms.create("tick",{periodInMinutes:0.5});});
