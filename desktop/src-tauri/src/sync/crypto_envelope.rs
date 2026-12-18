use crate::*;

use aes_gcm::{Aes256Gcm,KeyInit,Nonce,aead::{Aead,Payload}};
use hmac::{Hmac,Mac};
use base64::{engine::general_purpose::STANDARD,Engine};
use p256::{PublicKey,ecdh::EphemeralSecret,elliptic_curve::sec1::ToEncodedPoint};
use rand::{rngs::OsRng,RngCore};
use sha2::Sha256;
pub fn enc(bytes:impl AsRef<[u8]>)->String{STANDARD.encode(bytes)}
pub fn dec(v:&str)->Result<Vec<u8>>{Ok(STANDARD.decode(v)?)}
pub fn random<const N:usize>()->[u8;N]{let mut b=[0;N];OsRng.fill_bytes(&mut b);b}
pub fn derive(key:&[u8],salt:&[u8],info:&str)->[u8;32]{let mut out=[0;32];hkdf::Hkdf::<Sha256>::new(Some(salt),key).expand(info.as_bytes(),&mut out).unwrap();out}
pub fn ephemeral()->(EphemeralSecret,String){let sk=EphemeralSecret::random(&mut OsRng);let pubkey=enc(sk.public_key().to_encoded_point(false));(sk,pubkey)}
pub fn agree(sk:EphemeralSecret,peer:&str,salt:&[u8],pin:&str)->Result<[u8;32]>{
 ensure!(pin.len()==6&&pin.bytes().all(|c|c.is_ascii_digit())&&salt.len()==16);
 let pk=PublicKey::from_sec1_bytes(&dec(peer)?).map_err(|_|anyhow::anyhow!("无效公钥"))?;
 Ok(derive(sk.diffie_hellman(&pk).raw_secret_bytes(),salt,&format!("barroute-pair-v1:{pin}")))}
fn mac(key:&[u8],msg:&str)->Hmac<Sha256>{let mut m=<Hmac<Sha256> as Mac>::new_from_slice(key).unwrap();m.update(msg.as_bytes());m}
pub fn proof(key:&[u8],msg:&str)->String{enc(mac(key,msg).finalize().into_bytes())}
pub fn verify(key:&[u8],msg:&str,sig:&str)->Result<()>{mac(key,msg).verify_slice(&dec(sig)?).map_err(|_|anyhow::anyhow!("鉴权失败"))}
pub fn sign_text(method:&str,path:&str,ts:i64,nonce:&str,body:&[u8])->String{format!("{method}\n{path}\n{ts}\n{nonce}\n{}",sha(body))}
pub fn cipher(key:&[u8],aad:&str,data:&[u8],encrypt:bool)->Result<Vec<u8>>{
 ensure!(key.len()==32 && (encrypt||data.len()>=28));
 let iv=if encrypt{random::<12>()}else{data[..12].try_into()?};
 let c=Aes256Gcm::new(&derive(key,&iv,"barroute-envelope-v1").into());let n=&Nonce::from(iv);
 let p=Payload{msg:if encrypt{data}else{&data[12..]},aad:aad.as_bytes()};
 let bytes=if encrypt{c.encrypt(n,p)}else{c.decrypt(n,p)}.map_err(|_|anyhow::anyhow!("信封验证失败"))?;
 Ok(if encrypt{[iv.to_vec(),bytes].concat()}else{bytes})}
pub fn wrap(key:&[u8],aad:&str,v:&V)->Result<Vec<u8>>{let c=cipher(key,aad,&serde_json::to_vec(v)?,true)?;Ok(serde_json::to_vec(&json!({"iv":enc(&c[..12]),"ct":enc(&c[12..])}))?)}
pub fn unwrap(key:&[u8],aad:&str,buf:&[u8])->Result<V>{let v:V=serde_json::from_slice(buf)?;let mut c=dec(s(&v["iv"]))?;ensure!(c.len()==12);c.extend(dec(s(&v["ct"]))?);Ok(serde_json::from_slice(&cipher(key,aad,&c,false)?)?)}
