use crate::*;

use super::{Sync,protocol::*,crypto_envelope::*};
use axum::{Router,body::Bytes,extract::{ConnectInfo,DefaultBodyLimit,State,ws::{WebSocketUpgrade,Message}},response::{IntoResponse,Response},http::{HeaderMap,Method,Uri,StatusCode},routing::get,Json};
use std::net::SocketAddr;
fn auth(sync:&Sync,method:&str,path:&str,h:&HeaderMap,body:&[u8])->Result<(Peer,String)>{
 let get=|k:&str|h.get(k).and_then(|v|v.to_str().ok()).unwrap_or_default();
 let id=get("x-barroute-device");let ts=get("x-barroute-timestamp").parse()?;
 let p=sync.auth(method,path,id,ts,get("x-barroute-nonce"),get("x-barroute-sig"),body)?;
 Ok((p,format!("{id}{path}{ts}")))
}
async fn handle(State(sync):State<Arc<Sync>>,ConnectInfo(addr):ConnectInfo<SocketAddr>,method:Method,uri:Uri,h:HeaderMap,body:Bytes)->Response{
 if !local(addr.ip()){return StatusCode::FORBIDDEN.into_response()}
 let result=(||->Result<Response>{
 let path=uri.path_and_query().context("路径")?.as_str();let action=uri.path().strip_prefix("/sync/v1/").context("未知接口")?;
 let ip=addr.ip();let parse=||serde_json::from_slice::<V>(&body);
 match(method.as_str(),action){
 ("GET","hello")=>return Ok(Json(sync.hello()).into_response()),
 ("POST","pair/init") if body.len()<4096=>return Ok(Json(sync.start_pair(ip,parse()?)?).into_response()),
 ("POST","pair/confirm") if body.len()<4096=>return Ok(Json(sync.confirm(ip,parse()?)?).into_response()),
 _=>{}
 }
 let(p,aad)=auth(&sync,method.as_str(),path,&h,&body)?;let key=p.key()?;
 if (action=="push"||method==Method::PUT)&&sync.store.busy(){return Ok((StatusCode::CONFLICT,Json(json!({"code":"GENERATION_IN_PROGRESS"}))).into_response())}
 let json=match(method.as_str(),action){
 ("GET","manifest")=>{
  let since=url::form_urlencoded::parse(uri.query().unwrap_or("").as_bytes()).find(|(k,_)|k=="since").and_then(|(_,v)|v.parse().ok()).unwrap_or(0);
  manifest(&sync.store,since,&p)?
 },
 ("POST","pull")=>packet(&sync.store,&p,&unwrap(&key,&aad,&body)?)?,
 ("POST","push")=>{let count=apply(&sync.store,&p,unwrap(&key,&aad,&body)?)?;let _=sync.store.changes.send(json!({"type":"refresh"}));sync.log(&format!("接收 {count} 项变更"));json!({"applied":count})},
 ("GET"|"PUT","file")=>{
  let raw_rel=url::form_urlencoded::parse(uri.query().unwrap_or("").as_bytes()).find(|(k,_)|k=="path").map(|(_,v)|v.into_owned()).context("路径")?;
  let rel=relative(&raw_rel)?;ensure!(p.sync_include_prefs||!rel.starts_with("extensions/"));
  if method==Method::GET{
   let mut d=sync.store.data();if !p.sync_include_prefs{d["prefs"]=V::Null}
   let files=db::media::portable(&sync.store.root,&mut d)?;let file=files.get(rel).context("文件不存在")?;ensure!(file.metadata()?.len()<=67108864);
   let raw=fs::read(file)?;return Ok(([("X-Plain-SHA256",sha(&raw))],cipher(&key,&aad,&raw,true)?).into_response())
  }
  let raw=cipher(&key,&aad,&body,false)?;ensure!(raw.len()<=67108864&&h.get("x-plain-sha256").is_some_and(|v|v==sha(&raw).as_str()));
  db::media::write(&sync.store.root,rel,&raw)?;json!({"ok":true})
 },
 _=>return Ok(StatusCode::NOT_FOUND.into_response())
 };Ok(wrap(&key,&aad,&json)?.into_response())})();
 result.unwrap_or_else(|e|{
  let msg=e.to_string();
  if msg=="GENERATION_IN_PROGRESS"{(StatusCode::CONFLICT,Json(json!({"code":"GENERATION_IN_PROGRESS"}))).into_response()}
  else if msg=="文件不存在"||msg=="未知接口"{StatusCode::NOT_FOUND.into_response()}
  else{StatusCode::UNAUTHORIZED.into_response()}
 })
}
async fn events(State(sync):State<Arc<Sync>>,ConnectInfo(addr):ConnectInfo<SocketAddr>,h:HeaderMap,ws:WebSocketUpgrade)->Response{
 if !local(addr.ip()){return StatusCode::FORBIDDEN.into_response()}
 let Ok((peer,_))=auth(&sync,"GET","/sync/v1/events",&h,&[]) else{return StatusCode::UNAUTHORIZED.into_response()};
 ws.on_upgrade(move |mut socket|async move{
 struct InboundGuard(Arc<Sync>,String);
 impl Drop for InboundGuard{fn drop(&mut self){self.0.inbound.lock().remove(&self.1);}}
 sync.inbound.lock().insert(peer.device_id.clone());
 let _guard=InboundGuard(sync.clone(),peer.device_id.clone());
 let mut rx=sync.store.changes.subscribe();
 let mut ping=tokio::time::interval(std::time::Duration::from_secs(20));
 let mut flush=tokio::time::interval(std::time::Duration::from_millis(150));
 let mut pending:Option<(tokio::time::Instant,V)>=None;
 loop{tokio::select!{
  _=ping.tick()=>{if sync.peer(&peer.device_id).is_err()||socket.send(Message::Ping(Bytes::new())).await.is_err(){break}},
  _=flush.tick()=>{
   if let Some((due,_))=pending.as_ref(){
    if *due<=tokio::time::Instant::now()&&!sync.store.busy(){
     if let Some((_,v))=pending.take(){if socket.send(Message::Text(v.to_string().into())).await.is_err(){break}}
    }
   }
  },
  event=rx.recv()=>{if let Ok(v)=event{if v["type"]=="delta"{pending=Some((tokio::time::Instant::now()+std::time::Duration::from_millis(500),v));}}},
  msg=socket.recv()=>{if !matches!(msg,Some(Ok(Message::Ping(_)|Message::Pong(_)|Message::Text(_)))){break}}
 }} })
}
pub async fn serve(sync:Arc<Sync>,port:u16)->Result<()>{
 let listener=tokio::net::TcpListener::bind(("0.0.0.0",port)).await?;
 let app=Router::new().route("/sync/v1/events",get(events)).fallback(handle).layer(DefaultBodyLimit::max(192*1024*1024)).with_state(sync);
 axum::serve(listener,app.into_make_service_with_connect_info::<SocketAddr>()).await?;Ok(())}
