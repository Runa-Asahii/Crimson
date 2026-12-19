use crate::*;

use super::{Sync,protocol::*,crypto_envelope::*};
use axum::{Router,body::{Body,Bytes,to_bytes},extract::{ConnectInfo,DefaultBodyLimit,State,ws::{WebSocketUpgrade,Message}},response::{IntoResponse,Response},http::{HeaderMap,Method,Uri,StatusCode},routing::get,Json};
use std::net::SocketAddr;
fn hdr<'a>(h:&'a HeaderMap,k:&str)->&'a str{h.get(k).and_then(|v|v.to_str().ok()).unwrap_or_default()}
fn auth(sync:&Sync,method:&str,path:&str,h:&HeaderMap,body:&[u8])->Result<(Peer,String)>{
 let id=hdr(h,"x-barroute-device");let ts=hdr(h,"x-barroute-timestamp").parse()?;
 let p=sync.auth(method,path,id,ts,hdr(h,"x-barroute-nonce"),hdr(h,"x-barroute-sig"),body)?;
 Ok((p,format!("{id}{path}{ts}")))
}
async fn read_body_limited(body:Body,limit:usize)->Result<Vec<u8>>{
 let b=tokio::time::timeout(std::time::Duration::from_secs(30),to_bytes(body,limit)).await.map_err(|_|anyhow::anyhow!("REQUEST_TIMEOUT"))?.map_err(|_|anyhow::anyhow!("PAYLOAD_TOO_LARGE"))?;
 Ok(b.to_vec())
}
async fn handle(State(sync):State<Arc<Sync>>,ConnectInfo(addr):ConnectInfo<SocketAddr>,method:Method,uri:Uri,h:HeaderMap,body:Body)->Response{
 if !local(addr.ip()){return StatusCode::FORBIDDEN.into_response()}
 let Some(path)=uri.path_and_query().map(|x|x.as_str().to_owned()) else{return StatusCode::NOT_FOUND.into_response()};
 let Some(action)=uri.path().strip_prefix("/sync/v1/").map(str::to_owned) else{return StatusCode::NOT_FOUND.into_response()};
 let ip=addr.ip();
 let is_public=matches!((method.as_str(),action.as_str()),("GET","hello")|("POST","pair/init")|("POST","pair/confirm"));
 let limit=match (method.as_str(),action.as_str()){
  ("GET",_)=>0,
  ("POST","pair/init")|("POST","pair/confirm")=>4096,
  ("POST","pull")=>16*1024*1024,
  ("POST","push")=>192*1024*1024,
  ("PUT","file")=>64*1024*1024+28,
  _=>return StatusCode::NOT_FOUND.into_response(),
 };
 if !is_public{
  let Ok(ts)=hdr(&h,"x-barroute-timestamp").parse::<i64>() else{return StatusCode::UNAUTHORIZED.into_response()};
  if sync.pre_auth(hdr(&h,"x-barroute-device"),ts,hdr(&h,"x-barroute-nonce")).is_err(){return StatusCode::UNAUTHORIZED.into_response()}
 }
 if let Some(cl)=h.get("content-length").and_then(|v|v.to_str().ok()).and_then(|v|v.parse::<usize>().ok()){
  if cl>limit{return StatusCode::PAYLOAD_TOO_LARGE.into_response()}
 }
 let _permit=if limit>4096{
  match sync.body_slots.clone().try_acquire_owned(){Ok(p)=>Some(p),Err(_)=>return StatusCode::TOO_MANY_REQUESTS.into_response()}
 }else{None};
 let body_bytes=if limit==0{
  vec![]
 }else{
  match read_body_limited(body,limit).await{
   Ok(b)=>b,
   Err(e) if e.to_string()=="REQUEST_TIMEOUT"=>return StatusCode::REQUEST_TIMEOUT.into_response(),
   Err(e) if e.to_string()=="PAYLOAD_TOO_LARGE"=>return StatusCode::PAYLOAD_TOO_LARGE.into_response(),
   Err(_)=>return StatusCode::BAD_REQUEST.into_response(),
  }
 };
 let query=uri.query().unwrap_or("").to_owned();
 let sync_bg=sync.clone();
 let m_str=method.as_str().to_owned();
 let result=tokio::task::spawn_blocking(move||->Result<Response>{
  let parse=||serde_json::from_slice::<V>(&body_bytes);
  match(m_str.as_str(),action.as_str()){
   ("GET","hello")=>return Ok(Json(sync_bg.hello()).into_response()),
   ("POST","pair/init")=>return Ok(Json(sync_bg.start_pair(ip,parse()?)?).into_response()),
   ("POST","pair/confirm")=>return Ok(Json(sync_bg.confirm(ip,parse()?)?).into_response()),
   _=>{}
  }
  let(p,aad)=auth(&sync_bg,&m_str,&path,&h,&body_bytes)?;let key=p.key()?;
  if (action=="push"||m_str=="PUT")&&sync_bg.store.busy(){return Ok((StatusCode::CONFLICT,Json(json!({"code":"GENERATION_IN_PROGRESS"}))).into_response())}
  let json=match(m_str.as_str(),action.as_str()){
   ("GET","manifest")=>{
    let since=url::form_urlencoded::parse(query.as_bytes()).find(|(k,_)|k=="since").and_then(|(_,v)|v.parse().ok()).unwrap_or(0);
    manifest(&sync_bg.store,since,&p)?
   },
   ("POST","pull")=>packet(&sync_bg.store,&p,&unwrap(&key,&aad,&body_bytes)?)?,
   ("POST","push")=>{let count=apply(&sync_bg.store,&p,unwrap(&key,&aad,&body_bytes)?)?;let _=sync_bg.store.changes.send(json!({"type":"refresh"}));sync_bg.log(&format!("接收 {count} 项变更"));json!({"applied":count})},
   ("GET"|"PUT","file")=>{
    let raw_rel=url::form_urlencoded::parse(query.as_bytes()).find(|(k,_)|k=="path").map(|(_,v)|v.into_owned()).context("路径")?;
    let rel=relative(&raw_rel)?;ensure!(p.sync_include_prefs||!rel.starts_with("extensions/"));
    if m_str=="GET"{
     let mut d=sync_bg.store.data();if !p.sync_include_prefs{d["prefs"]=V::Null}
     let files=db::media::portable(&sync_bg.store.root,&mut d)?;let file=files.get(rel).context("文件不存在")?;ensure!(file.metadata()?.len()<=67108864);
     let raw=fs::read(file)?;return Ok(([("X-Plain-SHA256",sha(&raw))],cipher(&key,&aad,&raw,true)?).into_response())
    }
    let raw=cipher(&key,&aad,&body_bytes,false)?;ensure!(raw.len()<=67108864&&h.get("x-plain-sha256").is_some_and(|v|v==sha(&raw).as_str()));
    db::media::write(&sync_bg.store.root,rel,&raw)?;json!({"ok":true})
   },
   _=>return Ok(StatusCode::NOT_FOUND.into_response())
  };Ok(wrap(&key,&aad,&json)?.into_response())
 }).await.unwrap_or_else(|e|Err(anyhow::anyhow!(e)));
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
 impl Drop for InboundGuard{fn drop(&mut self){let mut m=self.0.inbound.lock();if let Some(c)=m.get_mut(&self.1){if *c<=1{m.remove(&self.1);}else{*c-=1;}}}}
 *sync.inbound.lock().entry(peer.device_id.clone()).or_insert(0)+=1;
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
  event=rx.recv()=>{match event{
   Ok(v) if v["type"]=="delta"=>{pending=Some((tokio::time::Instant::now()+std::time::Duration::from_millis(500),v));},
   Err(tokio::sync::broadcast::error::RecvError::Lagged(_))=>{pending=Some((tokio::time::Instant::now()+std::time::Duration::from_millis(500),json!({"type":"delta"})));},
   Err(tokio::sync::broadcast::error::RecvError::Closed)=>break,
   Ok(_)=>{}
  }},
  msg=socket.recv()=>{if !matches!(msg,Some(Ok(Message::Ping(_)|Message::Pong(_)|Message::Text(_)))){break}}
 }} })
}
pub async fn serve(sync:Arc<Sync>,port:u16)->Result<()>{
 let listener=tokio::net::TcpListener::bind(("0.0.0.0",port)).await?;
 let app=Router::new().route("/sync/v1/events",get(events)).fallback(handle).layer(DefaultBodyLimit::disable()).with_state(sync);
 axum::serve(listener,app.into_make_service_with_connect_info::<SocketAddr>()).await?;Ok(())}
