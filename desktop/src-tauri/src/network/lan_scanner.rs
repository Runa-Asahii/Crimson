use crate::*;

use futures_util::{stream,StreamExt};
pub async fn scan(args:&V)->Result<Vec<V>>{
 let mut ips=HashSet::from([std::net::Ipv4Addr::LOCALHOST]);
 if b(&args["lan"]){for i in if_addrs::get_if_addrs()?{if let if_addrs::IfAddr::V4(a)=i.addr{
 if a.ip.is_private()||sync::protocol::local(a.ip.into())&&!a.ip.is_loopback(){let net=u32::from(a.ip);let mask=u32::from(a.netmask)|0xffffff00;for n in 1..=254{let ip=std::net::Ipv4Addr::from((net&0xffffff00)|n);if u32::from(ip)&mask==net&mask{ips.insert(ip);}}}}}}
 let mut ports=if b(&args["images"]){vec![7860,8188]}else{vec![11434,8080,1234,5001,5000,8000]};
 for p in list(&args["ports"]).iter().take(8){if let Ok(n)=u16::try_from(num(p,0)){if n>0{ports.push(n)}}}
 let client=reqwest::Client::builder().no_proxy().redirect(reqwest::redirect::Policy::none()).timeout(std::time::Duration::from_millis(750)).build()?;
 let jobs=ips.into_iter().flat_map(|ip|ports.iter().copied().map(move|port|(ip,port))).collect::<Vec<_>>();
 Ok(stream::iter(jobs).map(|(ip,port)|{let c=client.clone();async move{
 let (path,kind)=match port{7860=>("/sdapi/v1/sd-models","SD_WEBUI"),8188=>("/system_stats","COMFY_UI"),11434=>("/api/tags","OLLAMA"),5001=>("/api/v1/model","KOBOLD_CPP"),5000=>("/v1/models","TEXT_GEN_WEBUI"),_=>("/v1/models","OPENAI_COMPAT")};
 let raw_base=format!("http://{ip}:{port}");let v=super::security::json_req(c.get(format!("{raw_base}{path}"))).await.ok()?;
 let stored_base=if kind=="OPENAI_COMPAT"{format!("{raw_base}/v1")}else{raw_base};
 if v.is_array()||["data","models","system","result"].iter().any(|k|v.get(k).is_some()){Some(json!({"baseUrl":stored_base,"providerType":kind,"name":format!("{kind} · {ip}"),"modelId":v["models"][0]["name"].as_str().unwrap_or(s(&v["data"][0]["id"]))}))}else{None}
 }}).buffer_unordered(48).filter_map(|v|async move{v}).collect().await)
}
