use crate::*;

use super::{Sync,discovery,server,client};
use tokio::time::{sleep,Duration};
impl Sync{
 fn candidate_peer(&self,peer:&super::protocol::Peer)->super::protocol::Peer{
  let mut out=peer.clone();
  if let Some(v)=self.found.lock().get(&peer.device_id).cloned(){
   let h=s(&v["host"]).to_owned();
   let pt=num(&v["httpPort"],47292).clamp(1,65535) as u16;
   if !h.is_empty(){
    out.last_host=h;out.last_port=pt;
   }
  }
  out
 }
 pub fn restart(self:&Arc<Self>,page:bool){
  let mut jobs=self.jobs.lock();for job in jobs.drain(..){job.abort()}self.sockets.lock().clear();
  let prefs=self.store.db.lock().data["prefs"].clone();let enabled=b(&prefs["syncServerEnabled"]);
  let self_id=s(&prefs["syncDeviceId"]).to_owned();
  if page||enabled{let a=self.clone();jobs.push(tokio::spawn(async move{if discovery::serve(a.clone()).await.is_err(){a.log("发现端口不可用，请使用手动地址")}}))}
  if enabled{let a=self.clone();jobs.push(tokio::spawn(async move{tokio::time::sleep(std::time::Duration::from_millis(80)).await;if server::serve(a.clone(),num(&prefs["syncPort"],47292).clamp(1024,65535) as u16).await.is_err(){a.log("同步服务端口占用")}}))}
  for p in self.store.peers().unwrap_or_default().into_iter().filter(|p|p.auto_sync_enabled&&(page||enabled)){
   let a=self.clone();let my_id=self_id.clone();jobs.push(tokio::spawn(async move{
    if my_id>p.device_id{sleep(Duration::from_millis(350)).await;}
    let mut delay=2;loop{
     let Ok(peer)=a.peer(&p.device_id)else{break};
     let candidate=a.candidate_peer(&peer);
     if my_id>peer.device_id&&a.inbound.lock().contains_key(&peer.device_id){
      sleep(Duration::from_secs(2)).await;continue;
     }
     let ok=if let Ok(l)=client::Link::new(&a,&candidate){l.watch().await.is_ok()}else{false};
     if !ok&&(candidate.last_host!=peer.last_host||candidate.last_port!=peer.last_port){
      if let Ok(l)=client::Link::new(&a,&peer){let _=l.watch().await;}
     }
     if a.sockets.lock().remove(&p.device_id){delay=2;}
     sleep(Duration::from_secs(delay)).await;delay=if delay>=8{30}else{delay*2};
    }
   }));
  }
 }
 pub async fn command(self:&Arc<Self>,op:&str,v:V)->Result<V>{
  let key=s(&v["deviceId"]);
  match op{
   "status"=>{},
   "configure"=>{let port=num(&v["port"],47292);ensure!((1024..=65535).contains(&port));self.store.edit(|d|{let p=&mut d["prefs"];p["syncServerEnabled"]=v["enabled"].clone();p["syncPort"]=json!(port);p["syncDeviceName"]=json!(s(&v["name"]).chars().take(48).collect::<String>());Ok(())})?;self.restart(true);},
   "page"=>self.restart(b(&v["open"])),
   "pin"=>{ensure!(b(&self.store.db.lock().data["prefs"]["syncServerEnabled"]),"请先开启服务");self.code();},
   "pair"=>{client::pair(self,s(&v["address"]),s(&v["pin"])).await?;self.log("配对成功")},
   "forget"=>{self.store.db.lock().conn.execute("DELETE FROM paired_devices WHERE deviceId=?",[key])?;self.restart(true);},
   "options"=>{let mut p=self.peer(key)?;p.auto_sync_enabled=b(&v["auto"]);if p.auto_sync_enabled{self.store.edit(|d|{d["prefs"]["syncServerEnabled"]=json!(true);Ok(())})?;}p.sync_include_prefs=b(&v["prefs"]);p.sync_include_keys=b(&v["keys"]);self.store.pair(&p)?;self.restart(true);},
   "sync"=>{let peer=self.peer(key)?;let candidate=self.candidate_peer(&peer);let mode=s(&v["mode"]);let msg=match client::Link::new(self,&candidate)?.run(mode,false).await{Ok(m)=>m,Err(_) if candidate.last_host!=peer.last_host||candidate.last_port!=peer.last_port=>client::Link::new(self,&peer)?.run(mode,false).await?,Err(e)=>return Err(e)};self.log(&msg);},
   _=>bail!("设备操作无效")
  }
  let h=self.hello();let code=self.pin.lock().clone();let peers=self.store.peers()?;
  let online:HashSet<String>=self.sockets.lock().iter().cloned().chain(self.inbound.lock().keys().cloned()).collect();
  Ok(json!({"hello":h,"pin":if code.1>now(){code.0}else{String::new()},"expires":code.1,"addresses":discovery::addresses().iter().map(|p|p.0.to_string()).collect::<Vec<_>>(),"peers":peers,"found":self.found.lock().values().cloned().collect::<Vec<_>>(),"logs":*self.logs.lock(),"online":online}))
 }
}
