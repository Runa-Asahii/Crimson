use crate::*;

use reqwest::{Client,RequestBuilder};
use std::{net::IpAddr,time::Duration};
pub fn private(host:&str)->bool{let h=host.trim_matches(['[',']']);h=="localhost"||h.ends_with(".local")||h.parse::<IpAddr>().is_ok_and(sync::protocol::local)}
pub fn is_public_ip(ip:IpAddr)->bool{!sync::protocol::local(ip)&&!ip.is_unspecified()&&!ip.is_multicast()&&match ip{IpAddr::V4(a)=>!a.is_link_local()&&a.octets()[0]!=0&&a.octets()[0]<224,IpAddr::V6(a)=>a.to_ipv4_mapped().is_none()&&a.segments()[0]&0xe000==0x2000}}
pub fn check(url:&str,allow:bool)->Result<url::Url>{let u=url::Url::parse(url)?;ensure!(u.username().is_empty()&&u.password().is_none());ensure!(u.scheme()=="https"||u.scheme()=="http"&&(allow||private(u.host_str().context("地址无效")?)),"已拦截公网明文 HTTP");Ok(u)}
pub fn http_for(p:&V,url:&url::Url,follow_redirects:bool)->Result<Client>{
 let is_lan=url.host_str().is_some_and(private);
 let total_timeout=(num(&p["firstTokenTimeoutSec"],120)+num(&p["streamIdleTimeoutSec"],60)+120).clamp(60,3600) as u64;
 let mut bld=Client::builder()
  .connect_timeout(Duration::from_secs(num(&p["connectTimeoutSec"],15).clamp(1,120) as u64))
  .timeout(Duration::from_secs(total_timeout));
 if is_lan{bld=bld.no_proxy();}
 bld=if follow_redirects{
  bld.redirect(reqwest::redirect::Policy::custom(|attempt|{
   if attempt.previous().len()>=5{return attempt.error("重定向次数过多");}
   let u=attempt.url();
   if u.scheme()!="https"{return attempt.error("已拦截非 HTTPS 重定向");}
   if u.host_str().is_some_and(private){return attempt.error("已拦截指向内网的重定向");}
   attempt.follow()
  }))
 }else{bld.redirect(reqwest::redirect::Policy::none())};
 Ok(bld.build()?)
}
pub fn http(p:&V)->Result<Client>{
 Ok(Client::builder().redirect(reqwest::redirect::Policy::none()).connect_timeout(Duration::from_secs(num(&p["connectTimeoutSec"],15).clamp(1,120)as u64)).timeout(Duration::from_secs(600)).build()?)
}
pub fn request(p:&V,url:&str,post:bool)->Result<RequestBuilder>{
 let uri=check(url,b(&p["allowInsecurePublicHttp"]))?;let client=http_for(p,&uri,false)?;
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
  let address=addrs[0];
  let c=Client::builder().resolve(host,address).redirect(reqwest::redirect::Policy::none()).connect_timeout(Duration::from_secs(20)).timeout(Duration::from_secs(120)).build()?;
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
