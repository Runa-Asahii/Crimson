use bar_route::{*,sync::protocol::*};
use serde_json::{json};use anyhow::Result;

use sync::{Sync,client,server,crypto_envelope::*};
use std::{sync::{Arc,atomic::Ordering},time::Duration};
fn local_store()->Result<(tempfile::TempDir,Arc<Sync>)>{let dir=tempfile::tempdir()?;let sync=Sync::new(db::Store::new(dir.path().into())?);Ok((dir,sync))}
#[test]fn pin_seal_and_boundary()->Result<()>{
 let(a,x)=ephemeral();let(b,y)=ephemeral();let salt=random::<16>();let k=agree(a,&y,&salt,"012345")?;let k2=agree(b,&x,&salt,"012345")?;assert_eq!(k,k2);verify(&k2,"confirm",&proof(&k,"confirm"))?;
 let buf=wrap(&k,"aad",&json!({"test":"ok"}))?;assert_eq!(unwrap(&k2,"aad",&buf)?["test"],"ok");assert!(unwrap(&k,"other",&buf).is_err());
 for ip in ["8.8.8.8","100.128.1.1","2001:db8::1"]{assert!(!local(ip.parse()?))}
 for path in ["media/../a","C:/data","extensions/./x","media/a\\b","media/x:y","media/x\0y"]{assert!(relative(path).is_err())}
 Ok(())
}
#[test]fn merge_branches_keys_and_tombstones()->Result<()>{
 let (_d1,a)=local_store()?;let (_d2,b)=local_store()?;let p=Peer::default();
 for (sync,key) in [(&a,"a"),(&b,"b")]{sync.store.edit(|d|{
 db::put(d,"cards",json!({"id":"c","name":"card"}))?;db::put(d,"chats",json!({"id":"h","characterId":"c","translations":{(key):key},"activeLeafNodeId":"missing"}))?;
 db::put(d,"nodes",json!({"id":key,"chatId":"h","content":key}))?;
 db::put(d,"profiles",json!({"id":"p","encryptedApiKey":crypto::seal(key)?,"extraHeaders":{"X":key}}))})?;std::thread::sleep(Duration::from_millis(3));}
 let mut events=a.store.changes.subscribe();
 let packet1=packet(&b.store,&p,&json!({}))?;assert_eq!(packet1["keys"],json!({}));apply(&a.store,&p,packet1)?;
 let d=a.store.data();assert_eq!(list(&d["nodes"]).len(),2);assert_eq!(d["chats"][0]["translations"],json!({"a":"a","b":"b"}));assert!(d["chats"][0]["activeLeafNodeId"].is_string());assert_eq!(d["profiles"][0]["extraHeaders"]["X"],"a");assert_eq!(crypto::open(s(&d["profiles"][0]["encryptedApiKey"]))?,"a");assert!(events.try_recv().is_err());
 b.store.edit(|d|{d["nodes"]=json!([]);Ok(())})?;apply(&a.store,&p,packet(&b.store,&p,&json!({}))?)?;assert_eq!(list(&a.store.data()["nodes"]).len(),1);
 assert!(Stamp::new("a".into(),10,"b".into()).wins(Some(&Stamp::new("a".into(),10,"a".into()))));
 assert_eq!(crypto::open(&crypto::seal("")?)?,"");
 // P1-4: enabling syncIncludeKeys after prior MERGE backfills keys; P1-5: empty extension dir restores cleanly; P2-2: chat translation merge bumps stamp even when receiver wins LWW
 let mut p_keys=Peer::default();p_keys.sync_include_keys=true;p_keys.sync_include_prefs=true;
 let m_a=manifest(&a.store,0,&p_keys)?;let m_b=manifest(&b.store,0,&p_keys)?;
 let req_keys=request(&m_a,&m_b,true,true,false);
 assert!(list(&req_keys["entities"]["connection_profiles"]).iter().any(|x|x=="p"));
 let pkt_keys=packet(&b.store,&p_keys,&req_keys)?;
 apply(&a.store,&p_keys,pkt_keys)?;
 assert_eq!(crypto::open(s(&a.store.data()["profiles"][0]["encryptedApiKey"]))?,"b");
 let mut ext_v=json!({"prefs":{"installedExtensions":[{"id":"empty_ext","localDir":"extensions/empty_ext"}]}});
 db::media::restore_paths(&a.store.root,&mut ext_v)?;
 assert!(a.store.root.join("extensions/empty_ext").is_dir());
 Ok(())
}
#[tokio::test(flavor="multi_thread",worker_threads=3)]
async fn live_server_replay_409_ws_no_echo()->Result<()>{
 let(_dir,a)=local_store()?;let(_dir2,b)=local_store()?;let addr=std::net::TcpListener::bind("127.0.0.1:0")?.local_addr()?;
 let task=tokio::spawn(server::serve(a.clone(),addr.port()));tokio::time::sleep(Duration::from_millis(120)).await;
 let mut p=client::pair(&b,&addr.to_string(),&a.code()).await?;let key=p.key()?;p.auto_sync_enabled=true;b.store.pair(&p)?;
 // R2-P1-2 / RE-P3-04: 伪造未鉴权 UDP found 候选不得覆写 paired_devices.last_host，且 sync() 须回退到已保存地址成功
 b.found.lock().insert(p.device_id.clone(),json!({"host":"192.168.250.250","httpPort":47999,"seen":now()}));
 b.command("sync",json!({"deviceId":p.device_id,"mode":"MERGE"})).await?;
 assert_eq!(b.peer(&p.device_id)?.last_host,addr.ip().to_string());
 b.found.lock().remove(&p.device_id);
 let id=b.hello()["deviceId"].as_str().unwrap().to_string();let ts=now();let nonce=hex::encode(random::<16>());let path="/sync/v1/push";let body=wrap(&key,&format!("{id}{path}{ts}"),&json!({}))?;let sig=proof(&key,&sign_text("POST",path,ts,&nonce,&body));
 // BF3-P1-02: unauthenticated request to /sync/v1/push must be rejected with 401 before buffering body
 let unauth=reqwest::Client::builder().no_proxy().build()?.post(format!("http://{addr}{path}")).body(vec![b'x';65536]).send().await?;
 assert_eq!(unauth.status(),401);
 a.store.generating.store(true,Ordering::SeqCst);
 for status in [409,401]{let r=reqwest::Client::builder().no_proxy().build()?.post(format!("http://{addr}{path}")).header("X-BarRoute-Device",&id).header("X-BarRoute-Timestamp",ts).header("X-BarRoute-Nonce",&nonce).header("X-BarRoute-Sig",&sig).body(body.clone()).send().await?;assert_eq!(r.status(),status)}
 a.store.generating.store(false,Ordering::SeqCst);
 let other=b.clone();let ws=tokio::spawn(async move{client::Link::new(&other,&p)?.watch().await});tokio::time::sleep(Duration::from_millis(420)).await;
 let mut events=b.store.changes.subscribe();a.store.edit(|d|db::put(d,"cards",json!({"id":"realtime","name":"ok"})))?;
 tokio::time::timeout(Duration::from_secs(2),async{while list(&b.store.data()["cards"]).is_empty(){tokio::time::sleep(Duration::from_millis(30)).await}}).await?;
 tokio::time::sleep(Duration::from_millis(620)).await;let mut n=0;while let Ok(e)=events.try_recv(){assert_ne!(e["type"],"delta");n+=1}assert!(n<=1);
 task.abort();ws.abort();Ok(())
}
