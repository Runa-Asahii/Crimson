use crate::*;

use reqwest::{Client,RequestBuilder};
use std::{net::IpAddr,time::Duration};
pub fn private(host:&str)->bool{let h=host.trim_matches(['[',']']).trim_end_matches('.').to_ascii_lowercase();h=="localhost"||h.ends_with(".local")||h.parse::<IpAddr>().is_ok_and(sync::protocol::local)}
pub fn is_public_ip(ip:IpAddr)->bool{!sync::protocol::local(ip)&&!ip.is_unspecified()&&!ip.is_multicast()&&match ip{IpAddr::V4(a)=>!a.is_link_local()&&a.octets()[0]!=0&&a.octets()[0]<224,IpAddr::V6(a)=>a.to_ipv4_mapped().is_none()&&a.segments()[0]&0xe000==0x2000}}
pub fn check(url:&str,allow:bool)->Result<url::Url>{let u=url::Url::parse(url)?;ensure!(u.username().is_empty()&&u.password().is_none());ensure!(u.scheme()=="https"||u.scheme()=="http"&&(allow||private(u.host_str().context("地址无效")?)),"已拦截公网明文 HTTP");Ok(u)}
pub fn http_for(p:&V,url:&url::Url)->Result<Client>{
 let is_lan=url.host_str().is_some_and(private);
 let total_timeout=(num(&p["firstTokenTimeoutSec"],120)+num(&p["streamIdleTimeoutSec"],60)+120).clamp(60,3600) as u64;
 let mut bld=Client::builder()
  .connect_timeout(Duration::from_secs(num(&p["connectTimeoutSec"],15).clamp(1,120) as u64))
  .timeout(Duration::from_secs(total_timeout))
  .redirect(reqwest::redirect::Policy::none());
 if is_lan{bld=bld.no_proxy();}
 Ok(bld.build()?)
}
pub fn request(p:&V,url:&str,post:bool)->Result<RequestBuilder>{
 let uri=check(url,b(&p["allowInsecurePublicHttp"]))?;let client=http_for(p,&uri)?;
 let mut r=if post{client.post(uri)}else{client.get(uri)};
 if let Some(enc)=p["encryptedApiKey"].as_str().filter(|s|!s.is_empty()){let key=crypto::open(enc)?;let key=key.trim().to_owned();if !key.is_empty(){r=match s(&p["providerType"]){"CLAUDE"=>r.header("x-api-key",key),"GEMINI"=>r.header("x-goog-api-key",key),_=>r.bearer_auth(key)}}}
 if p["providerType"]=="CLAUDE"{r=r.header("anthropic-version","2023-06-01")}
 if let Some(map)=p["extraHeaders"].as_object(){for(k,v)in map{ensure!(!matches!(k.to_lowercase().as_str(),"host"|"content-length"|"transfer-encoding"|"connection"));r=r.header(k,s(v))}}
 Ok(r)
}
pub async fn read(mut resp:reqwest::Response,max:usize)->Result<Vec<u8>>{
 let status=resp.status();
 if !status.is_success(){
  let mut err_buf=vec![];while let Some(c)=resp.chunk().await.ok().flatten(){if err_buf.len()+c.len()>4096{break}err_buf.extend(c)}
  let detail=String::from_utf8_lossy(&err_buf);
  let clean=engine::re(r"(?i)(bearer\s+|sk-|ant-|AIza)[A-Za-z0-9._-]{6,}").replace_all(detail.trim(),"[已脱敏]");
  let snippet:String=clean.chars().take(160).collect();
  if snippet.is_empty(){bail!("HTTP {}",status.as_u16())}else{bail!("HTTP {} {snippet}",status.as_u16())}
 }
 let mut bytes=vec![];while let Some(c)=resp.chunk().await?{ensure!(bytes.len()+c.len()<=max);bytes.extend(c)}Ok(bytes)
}
pub async fn json_req(r:RequestBuilder)->Result<V>{Ok(serde_json::from_slice(&read(r.send().await?,48*1024*1024).await?)?)}
pub async fn public_fetch(url:&str,max:usize)->Result<Vec<u8>>{
 let mut current=url.to_owned();
 for _ in 0..=5{
  let u=check(&current,false)?;ensure!(u.scheme()=="https","仅允许 HTTPS 公网地址");
  let host=u.host_str().context("host")?;
  ensure!(!private(host),"已拦截内网地址");
  let port=u.port_or_known_default().unwrap_or(443);
  let addrs:Vec<_>=tokio::net::lookup_host((host,port)).await?.collect();
  ensure!(!addrs.is_empty()&&addrs.iter().all(|a|is_public_ip(a.ip())),"目标解析为非公网地址，已拦截");
  let c=Client::builder().resolve_to_addrs(host,&addrs).redirect(reqwest::redirect::Policy::none()).connect_timeout(Duration::from_secs(20)).timeout(Duration::from_secs(120)).build()?;
  let resp=c.get(&current).send().await?;
  if resp.status().is_redirection(){
   let loc=resp.headers().get(reqwest::header::LOCATION).and_then(|v|v.to_str().ok()).context("重定向缺失目标")?;
   current=u.join(loc)?.to_string();
   continue;
  }
  return read(resp,max).await;
 }
 bail!("重定向次数过多")
}
pub async fn public_image(url:&str)->Result<Vec<u8>>{
 public_fetch(url,32*1024*1024).await
}

/// 仅公网 HTTPS 请求的逐跳安全校验：HTTPS + 443 端口 + 无 userinfo + 非内网主机 + 调用方逐跳白名单。
fn guard_hop(u:&url::Url,hop_ok:&(dyn Fn(&url::Url)->bool+Send+Sync))->Result<()>{
 ensure!(u.username().is_empty()&&u.password().is_none(),"已拦截带凭据的地址");
 ensure!(u.scheme()=="https","仅允许 HTTPS 公网地址");
 ensure!(u.port().map_or(true,|p|p==443),"仅允许 HTTPS 443 端口");
 let host=u.host_str().context("host")?;
 ensure!(!private(host),"已拦截内网地址");
 ensure!(hop_ok(u),"已拦截非官方更新地址");
 Ok(())
}
async fn guarded_send(url:&str,headers:&[(&str,&str)],hop_ok:&(dyn Fn(&url::Url)->bool+Send+Sync),timeout:u64)->Result<reqwest::Response>{
 let mut current=url.to_owned();
 for _ in 0..=5{
  let u=check(&current,false)?;guard_hop(&u,hop_ok)?;
  let host=u.host_str().context("host")?.to_owned();
  let port=u.port_or_known_default().unwrap_or(443);
  let addrs:Vec<_>=tokio::net::lookup_host((host.as_str(),port)).await?.collect();
  ensure!(!addrs.is_empty()&&addrs.iter().all(|a|is_public_ip(a.ip())),"目标解析为非公网地址，已拦截");
  let c=Client::builder().resolve_to_addrs(&host,&addrs).redirect(reqwest::redirect::Policy::none()).connect_timeout(Duration::from_secs(20)).timeout(Duration::from_secs(timeout)).build()?;
  let mut req=c.get(u.clone());
  for (k,v) in headers{req=req.header(*k,*v);}
  let resp=req.send().await?;
  if resp.status().is_redirection(){
   let loc=resp.headers().get(reqwest::header::LOCATION).and_then(|v|v.to_str().ok()).context("重定向缺失目标")?;
   current=u.join(loc)?.to_string();
   continue;
  }
  return Ok(resp);
 }
 bail!("重定向次数过多")
}
/// 与 public_fetch 相同的安全边界（仅 HTTPS、DNS 锁定公网 IP、关闭自动重定向、最多 5 跳），并在每一跳额外执行 hop_ok 白名单校验。
pub async fn public_fetch_guarded(url:&str,max:usize,headers:&[(&str,&str)],hop_ok:&(dyn Fn(&url::Url)->bool+Send+Sync))->Result<Vec<u8>>{
 read(guarded_send(url,headers,hop_ok,120).await?,max).await
}
/// 流式下载到文件，同时增量计算 SHA-256；任何失败都会删除目标文件。返回 (字节数, 小写 SHA-256)。
pub async fn public_download_guarded_to_file(url:&str,dest:&std::path::Path,max_bytes:u64,headers:&[(&str,&str)],hop_ok:&(dyn Fn(&url::Url)->bool+Send+Sync),mut on_progress:impl FnMut(u64,Option<u64>)+Send)->Result<(u64,String)>{
 use sha2::Digest;
 use std::io::Write;
 let result:Result<(u64,String)>=async{
  let mut resp=guarded_send(url,headers,hop_ok,1800).await?;
  let status=resp.status();
  ensure!(status.is_success(),"HTTP {}",status.as_u16());
  let total=resp.content_length();
  ensure!(total.map_or(true,|t|t<=max_bytes),"更新包超过大小上限");
  if let Some(dir)=dest.parent(){fs::create_dir_all(dir)?;}
  let mut file=fs::File::create(dest)?;
  let mut hasher=sha2::Sha256::new();
  let mut done=0u64;
  on_progress(0,total);
  while let Some(chunk)=resp.chunk().await?{
   done+=chunk.len() as u64;
   ensure!(done<=max_bytes,"更新包超过大小上限");
   hasher.update(&chunk);
   file.write_all(&chunk)?;
   on_progress(done,total);
  }
  file.flush()?;
  Ok((done,hex::encode(hasher.finalize())))
 }.await;
 if result.is_err(){let _=fs::remove_file(dest);}
 result
}
