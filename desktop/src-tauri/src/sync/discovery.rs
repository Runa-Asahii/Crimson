use crate::*;

use super::{Sync,protocol::*};
use std::net::{Ipv4Addr,SocketAddr};
use tokio::{net::UdpSocket,time::{interval,Duration}};
fn iface_rank(name:&str,ip:Ipv4Addr)->(u8,u8){
 let lo=name.to_ascii_lowercase();
 let virt=["vethernet","wsl","hyper-v","docker","tailscale","wireguard","utun","tun","tap","clash","sing-box","mihomo","zerotier","vmware","virtualbox","meta"].iter().any(|k|lo.contains(k));
 let o=ip.octets();
 let net_prio=if o[0]==192&&o[1]==168{0}else if o[0]==10{1}else if o[0]==172&&(16..=31).contains(&o[1]){2}else{3};
 (if virt{1}else{0},net_prio)
}
pub fn addresses()->Vec<(Ipv4Addr,Ipv4Addr)>{
 let mut items:Vec<_>=if_addrs::get_if_addrs().unwrap_or_default().into_iter().filter_map(|i|match i.addr{
  if_addrs::IfAddr::V4(a) if !a.ip.is_loopback()&&local(a.ip.into())=>Some((iface_rank(&i.name,a.ip),(a.ip,a.broadcast?))),
  _=>None
 }).collect();
 items.sort_by_key(|(rank,_)|*rank);
 items.into_iter().map(|(_,pair)|pair).collect()
}
pub async fn serve(sync:Arc<Sync>)->Result<()>{
 let sock=socket2::Socket::new(socket2::Domain::IPV4,socket2::Type::DGRAM,None)?;
 sock.set_reuse_address(true)?;sock.set_broadcast(true)?;sock.set_nonblocking(true)?;sock.bind(&SocketAddr::from(([0,0,0,0],47291)).into())?;
 let socket=UdpSocket::from_std(sock.into())?;let mut tick=interval(Duration::from_secs(3));let mut buf=[0;513];
 loop{tokio::select!{
 _=tick.tick()=>{let data=serde_json::to_vec(&sync.hello())?;if data.len()<=512{for addr in addresses().into_iter().map(|x|x.1).chain([Ipv4Addr::BROADCAST]){let _=socket.send_to(&data,(addr,47291)).await;}}
 sync.found.lock().retain(|_,h|now()-num(&h["seen"],0)<12000);},
 received=socket.recv_from(&mut buf)=>{let(n,addr)=received?;if !local(addr.ip())||n>512{continue}
 if let Ok(mut v)=serde_json::from_slice::<V>(&buf[..n]){if v["proto"]==PROTO && v["deviceId"]!=sync.hello()["deviceId"]{
 let dev_id=s(&v["deviceId"]).to_owned();
 let new_host=addr.ip().to_string();
 let new_port=num(&v["httpPort"],47292).clamp(1,65535) as u16;
 v["host"]=json!(&new_host);v["seen"]=json!(now());sync.found.lock().insert(dev_id.clone(),v);
 if let Ok(mut peer)=sync.peer(&dev_id){
  if peer.last_host!=new_host||peer.last_port!=new_port{
   peer.last_host=new_host;peer.last_port=new_port;
   let _=sync.store.pair(&peer);
  }
 }}}}
 }}
}
