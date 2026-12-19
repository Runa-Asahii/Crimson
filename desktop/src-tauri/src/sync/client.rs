use crate::*;

use super::{Sync,protocol::*,crypto_envelope::*};
use reqwest::{Client,Method,header::HeaderMap};
use std::net::{SocketAddr,IpAddr};
use futures_util::StreamExt;
use tokio_tungstenite::tungstenite::client::IntoClientRequest;
fn http()->Result<Client>{Ok(Client::builder().no_proxy().redirect(reqwest::redirect::Policy::none()).connect_timeout(std::time::Duration::from_secs(6)).timeout(std::time::Duration::from_secs(120)).build()?)}
pub fn addr(p:&Peer)->Result<SocketAddr>{let ip:IpAddr=p.last_host.parse()?;ensure!(local(ip));Ok(SocketAddr::new(ip,p.last_port))}
pub async fn pair(sync:&Sync,address:&str,pin:&str)->Result<Peer>{
 let host:SocketAddr=address.parse()?;ensure!(local(host.ip()),"仅允许私有地址");
 let url=format!("http://{host}/sync/v1/pair");let client=http()?;
 let(sk,pk)=ephemeral();let mut hello=sync.hello();hello["clientPubKeyB64"]=json!(pk);
 let v:V=client.post(format!("{url}/init")).json(&hello).send().await?.error_for_status()?.json().await?;
 let cid=s(&v["challengeId"]);let salt=dec(s(&v["saltB64"]))?;let key=agree(sk,s(&v["serverPubKeyB64"]),&salt,pin)?;
 let h:V=client.post(format!("{url}/confirm")).json(&json!({"challengeId":cid,"clientProofB64":proof(&key,&format!("confirm:{}:{cid}",s(&hello["deviceId"])))})).send().await?.error_for_status()?.json().await?;
 verify(&key,&format!("server:{}:{cid}",s(&h["deviceId"])),s(&h["serverProofB64"]))?;
 let p=super::paired(&h,host.ip(),host.port(),&derive(&key,&salt,"barroute-secret-v1"))?;sync.store.pair(&p)?;Ok(p)
}
fn headers(key:&[u8],id:&str,method:&str,path:&str,ts:i64,body:&[u8])->Result<HeaderMap>{
 let nonce=hex::encode(random::<16>());let sig=proof(key,&sign_text(method,path,ts,&nonce,body));
 let mut h=HeaderMap::new();for(k,v) in [("x-barroute-device",id),("x-barroute-timestamp",&ts.to_string()),("x-barroute-nonce",&nonce),("x-barroute-sig",&sig)]{h.insert(k,v.parse()?);}Ok(h)}
pub struct Link<'a>{pub p:&'a Peer,pub sync:&'a Sync,pub id:String,pub key:Vec<u8>,client:Client}
impl<'a> Link<'a>{
 pub fn new(sync:&'a Sync,p:&'a Peer)->Result<Self>{Ok(Self{p,sync,id:s(&sync.hello()["deviceId"]).into(),key:p.key()?,client:http()?})}
 async fn request(&self,method:Method,action:&str,input:V,raw:Option<Vec<u8>>)->Result<V>{
 let path=format!("/sync/v1/{action}");let ts=now();let aad=format!("{}{path}{ts}",self.id);
 let mut digest=None;
 let body=if let Some(data)=raw{digest=Some(sha(&data));cipher(&self.key,&aad,&data,true)?}else if method==Method::POST{wrap(&self.key,&aad,&input)?}else{vec![]};
 let mut h=headers(&self.key,&self.id,method.as_str(),&path,ts,&body)?;
 if let Some(hash)=digest{h.insert("x-plain-sha256",hash.parse()?);}
 let mut resp=self.client.request(method.clone(),format!("http://{}{path}",addr(self.p)?)).headers(h).body(body).send().await?;
 ensure!(resp.status()!=409,"GENERATION_IN_PROGRESS");ensure!(resp.status().is_success(),"同步被拒绝");
 let file=action.starts_with("file?")&&method==Method::GET;
 let hash=resp.headers().get("x-plain-sha256").cloned();let mut data=Vec::new();
 while let Some(chunk)=resp.chunk().await?{ensure!(data.len()+chunk.len()<=if file{67108892}else{192*1024*1024});data.extend(chunk)}
 if file{let bytes=cipher(&self.key,&aad,&data,false)?;ensure!(hash.is_some_and(|x|x==sha(&bytes).as_str()));
 let query=action.split_once('?').map(|(_,q)|q).unwrap_or("");
 let rel=url::form_urlencoded::parse(query.as_bytes()).find(|(k,_)|k=="path").map(|(_,v)|v.into_owned()).context("路径")?;
 db::media::write(&self.sync.store.root,relative(&rel)?,&bytes)?;return Ok(V::Null)}
 unwrap(&self.key,&aad,&data)
 }
 async fn files(&self,from:&V,to:&V,push:bool,prefs:bool)->Result<()>{
 for v in list(&from["files"]){let path=relative(s(&v["relPath"]))?;
 if (!prefs&&path.starts_with("extensions/"))||list(&to["files"]).iter().any(|a|a["relPath"]==v["relPath"]&&a["sha256"]==v["sha256"]){continue}
 let action=format!("file?path={}",percent_encoding::utf8_percent_encode(path,percent_encoding::NON_ALPHANUMERIC));
 if push{let file=db::media::inside(&self.sync.store.root,path)?;ensure!(file.metadata()?.len()<=67108864);self.request(Method::PUT,&action,V::Null,Some(fs::read(file)?)).await?;}else{self.request(Method::GET,&action,V::Null,None).await?;}
 }Ok(())}
 pub async fn run(&self,mode:&str,auto:bool)->Result<String>{
 let _guard=self.sync.gate.lock().await;let store=&self.sync.store;ensure!(!store.busy(),"GENERATION_IN_PROGRESS");
 let since=if auto{(self.p.last_sync_at-120000).max(0)}else{0};
 let start=now();let other=self.request(Method::GET,&format!("manifest?since={since}"),V::Null,None).await?;
 // 仅在 HMAC + AES-GCM 校验通过的远端响应成功后，才持久化候选 DHCP 地址
 if let Ok(mut saved)=self.sync.peer(&self.p.device_id){
  if saved.last_host!=self.p.last_host||saved.last_port!=self.p.last_port{
   saved.last_host=self.p.last_host.clone();saved.last_port=self.p.last_port;
   let _=self.sync.store.pair(&saved);
  }
 }
 ensure!(!b(&other["isGenerating"]),"GENERATION_IN_PROGRESS");
 let mut here=manifest(store,since,self.p)?;let keys=self.p.sync_include_keys&&b(&other["includeKeys"]);let prefs=self.p.sync_include_prefs&&b(&other["includePrefs"]);
 let mut got=0;let mut sent=0;
 if mode!="PUSH"{let req=request(&here,&other,keys,prefs,mode=="PULL");
 let packet=self.request(Method::POST,"pull",req,None).await?;
 self.files(&other,&here,false,prefs).await?;got=apply(store,self.p,packet)?;
 if got>0&&mode=="MERGE"{here=manifest(store,since,self.p)?;}}
 if mode!="PULL"{let req=request(&other,&here,keys,prefs,mode=="PUSH");
 let packet=packet(store,self.p,&req)?;
 self.files(&here,&other,true,prefs).await?;
 sent=num(&self.request(Method::POST,"push",packet,None).await?["applied"],0);}
 let mut p=self.sync.peer(&self.p.device_id)?;p.last_sync_at=start;self.sync.store.pair(&p)?;
 Ok(format!("接收 {got} 项，发送 {sent} 项。冲突按时间及内容摘要裁决"))
 }
 pub async fn watch(&self)->Result<()>{
 let path="/sync/v1/events";let mut req=format!("ws://{}{path}",addr(self.p)?).into_client_request()?;
 req.headers_mut().extend(headers(&self.key,&self.id,"GET",path,now(),&[])?);
 let(mut ws,_)=tokio_tungstenite::connect_async(req).await?;let mut changes=self.sync.store.changes.subscribe();
 self.sync.sockets.lock().insert(self.p.device_id.clone());
 let mut due=Some(tokio::time::Instant::now());let mut tick=tokio::time::interval(tokio::time::Duration::from_millis(100));
 loop{tokio::select!{
 _=tick.tick()=>{if due.is_some_and(|t|t<=tokio::time::Instant::now())&&!self.sync.store.busy(){
 let mut peer=self.sync.peer(&self.p.device_id)?;ensure!(peer.auto_sync_enabled);
 if peer.last_sync_at>0&&now()-peer.last_sync_at>85*86_400_000{
  self.sync.log("超过 85 天未同步（墓碑可能已过期），已暂停自动合并，请手动选择同步方向");
  due=None;
  continue;
 }
 // 沿用本连接验证过的候选地址，直到 manifest AES-GCM 双向验证通过后再落盘
 peer.last_host=self.p.last_host.clone();peer.last_port=self.p.last_port;
 match Link::new(self.sync,&peer)?.run("MERGE",true).await{
  Ok(msg)=>{self.sync.log(&msg);due=None;let _=self.sync.store.changes.send(json!({"type":"refresh"}));},
  Err(e) if e.to_string()=="GENERATION_IN_PROGRESS"=>{due=Some(tokio::time::Instant::now()+tokio::time::Duration::from_millis(1500));},
  Err(e)=>return Err(e),
 }}},
 event=changes.recv()=>{match event{
  Ok(e) if e["type"]=="delta"=>{due=Some(tokio::time::Instant::now()+tokio::time::Duration::from_millis(500));},
  Err(tokio::sync::broadcast::error::RecvError::Lagged(_))=>{due=Some(tokio::time::Instant::now()+tokio::time::Duration::from_millis(500));},
  _=>{}
 }},
 msg=ws.next()=>{match msg{Some(Ok(m)) if m.is_text()=>{let e:V=serde_json::from_str(m.to_text()?)?;if e["type"]=="delta"&&e["originDeviceId"]!=self.id{due=Some(tokio::time::Instant::now())}},Some(Ok(m)) if m.is_ping()||m.is_pong()=>{},_=>bail!("断线")}}
 }}
 }
}
