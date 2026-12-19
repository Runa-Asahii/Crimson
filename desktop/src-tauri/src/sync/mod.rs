use crate::*;

pub mod crypto_envelope;
pub mod protocol;
pub mod server;
pub mod client;
pub mod discovery;
pub mod manager;
use parking_lot::Mutex;
use protocol::*;
use db::Store;
use crypto_envelope::*;
use std::net::IpAddr;
use rand::Rng;
pub struct Sync{
 pub store:Arc<Store>,pub pin:Mutex<(String,i64)>,challenges:Mutex<HashMap<String,(IpAddr,i64,[u8;32],Vec<u8>,V)>>,attempts:Mutex<HashMap<IpAddr,Vec<i64>>>,nonces:Mutex<HashMap<String,i64>>,pub found:Mutex<HashMap<String,V>>,pub logs:Mutex<Vec<String>>,pub sockets:Mutex<HashSet<String>>,pub inbound:Mutex<HashMap<String,usize>>,pub gate:tokio::sync::Mutex<()>,pub jobs:Mutex<Vec<tokio::task::JoinHandle<()>>>,pub body_slots:Arc<tokio::sync::Semaphore>
}
impl Sync{
 pub fn new(store:Arc<Store>)->Arc<Self>{Arc::new(Self{store,pin:Default::default(),challenges:Default::default(),attempts:Default::default(),nonces:Default::default(),found:Default::default(),logs:Default::default(),sockets:Default::default(),inbound:Default::default(),gate:Default::default(),jobs:Default::default(),body_slots:Arc::new(tokio::sync::Semaphore::new(2))})}
 pub fn log(&self,text:&str){let mut l=self.logs.lock();l.insert(0,format!("{}  {text}",chrono::Local::now().format("%H:%M:%S")));l.truncate(50);}
 pub fn hello(&self)->V{let db=self.store.db.lock();let p=&db.data["prefs"];json!({"proto":PROTO,"deviceId":p["syncDeviceId"],"deviceName":p["syncDeviceName"],"httpPort":p["syncPort"],"platform":"windows","appVersion":env!("CARGO_PKG_VERSION"),"timestamp":now(),"pairable":self.pin.lock().1>now()})}
 pub fn code(&self)->String{let pin=format!("{:06}",rand::rngs::OsRng.gen_range(0..1000000));self.challenges.lock().clear();*self.pin.lock()=(pin.clone(),now()+300000);pin}
 pub fn peer(&self,id:&str)->Result<Peer>{self.store.peers()?.into_iter().find(|p|p.device_id==id).context("设备未配对")}
 pub fn start_pair(&self,ip:IpAddr,v:V)->Result<V>{
 ensure!(local(ip));let ts=now();let mut attempts=self.attempts.lock();attempts.retain(|_,xs|{xs.retain(|x|ts-*x<60000);!xs.is_empty()});let tries=attempts.entry(ip).or_default();ensure!(tries.len()<5,"配对过于频繁");tries.push(ts);drop(attempts);
 let(pin,expires)=self.pin.lock().clone();ensure!(expires>ts&&s(&v["deviceId"])!=s(&self.hello()["deviceId"])&&uuid::Uuid::parse_str(s(&v["deviceId"])).is_ok());
 let(sk,pk)=ephemeral();let salt=random::<16>();let cid=uid();let key=agree(sk,s(&v["clientPubKeyB64"]),&salt,&pin)?;
 let mut ch=self.challenges.lock();ch.retain(|_,x|x.1>ts);ch.insert(cid.clone(),(ip,expires,key,salt.to_vec(),v));
 Ok(json!({"challengeId":cid,"serverPubKeyB64":pk,"saltB64":enc(salt)}))
 }
 pub fn confirm(&self,ip:IpAddr,v:V)->Result<V>{
 let cid=s(&v["challengeId"]);let(host,expires,key,salt,client)=self.challenges.lock().remove(cid).context("挑战已失效")?;
 let client_id=s(&client["deviceId"]);ensure!(ip==host&&now()<expires);
 verify(&key,&format!("confirm:{client_id}:{cid}"),s(&v["clientProofB64"]))?;
 {let mut pin=self.pin.lock();ensure!(pin.1==expires);*pin=Default::default();}
 let mut h=self.hello();let id=s(&h["deviceId"]);let secret=derive(&key,&salt,"barroute-secret-v1");
 self.store.pair(&paired(&client,ip,num(&client["httpPort"],47292).clamp(1,65535) as u16,&secret)?)?;
 h["serverProofB64"]=json!(proof(&key,&format!("server:{id}:{cid}")));Ok(h)
 }
 pub fn pre_auth(&self,id:&str,ts:i64,nonce:&str)->Result<Peer>{
 ensure!(now().abs_diff(ts)<=120000&&nonce.len()==32&&nonce.bytes().all(|c|c.is_ascii_hexdigit()));
 let p=self.peer(id)?;
 let mut set=self.nonces.lock();set.retain(|_,t|now()-*t<300000);
 ensure!(set.len()<50000&&!set.contains_key(nonce),"请求重复");
 Ok(p)
 }
 pub fn auth(&self,method:&str,path:&str,id:&str,ts:i64,nonce:&str,sig:&str,body:&[u8])->Result<Peer>{
 ensure!(now().abs_diff(ts)<=120000&&nonce.len()==32&&nonce.bytes().all(|c|c.is_ascii_hexdigit()));
 let p=self.peer(id)?;verify(&p.key()?,&sign_text(method,path,ts,nonce,body),sig)?;
 let mut set=self.nonces.lock();set.retain(|_,t|now()-*t<300000);ensure!(set.len()<50000&&!set.contains_key(nonce),"请求重复");set.insert(nonce.into(),now());Ok(p)
 }
}
fn paired(h:&V,ip:IpAddr,port:u16,key:&[u8])->Result<Peer>{
 ensure!(local(ip)&&port>0&&uuid::Uuid::parse_str(s(&h["deviceId"])).is_ok());
 Ok(Peer{device_id:s(&h["deviceId"]).into(),device_name:s(&h["deviceName"]).chars().take(80).collect(),platform:s(&h["platform"]).into(),last_host:ip.to_string(),last_port:port,encrypted_secret:crypto::seal(&enc(key))?,sync_include_prefs:true,paired_at:now(),..Default::default()})}
