use crate::*;

use windows_sys::Win32::{Foundation::LocalFree,Security::Cryptography::*};
use base64::{engine::general_purpose::STANDARD,Engine};
use zeroize::Zeroize;
fn dpapi(input:&[u8],encrypt:bool)->Result<Vec<u8>>{
 use std::ptr::{null,null_mut};
 let src=CRYPT_INTEGER_BLOB{cbData:input.len().try_into()?,pbData:input.as_ptr() as *mut _};
 let mut out=CRYPT_INTEGER_BLOB{cbData:0,pbData:null_mut()};
 unsafe{
 let ok=if encrypt{CryptProtectData(&src,null(),null(),null(),null(),CRYPTPROTECT_UI_FORBIDDEN,&mut out)}else{CryptUnprotectData(&src,null_mut(),null(),null(),null(),CRYPTPROTECT_UI_FORBIDDEN,&mut out)};
 ensure!(ok!=0,"Windows 密钥保护失败");
 if out.pbData.is_null()||out.cbData==0{if !out.pbData.is_null(){LocalFree(out.pbData.cast());}return Ok(Vec::new());}
 let slice=std::slice::from_raw_parts_mut(out.pbData,out.cbData as usize);
 let data=slice.to_vec();slice.zeroize(); LocalFree(out.pbData.cast());Ok(data)
 }}
pub fn seal(text:&str)->Result<String>{if text.is_empty(){return Ok(String::new())}Ok(STANDARD.encode(dpapi(text.as_bytes(),true)?))}
pub fn open(text:&str)->Result<String>{if text.is_empty(){return Ok(String::new())}Ok(String::from_utf8(dpapi(&STANDARD.decode(text)?,false)?)?)}
#[test] fn windows_protection()->Result<()>{assert_eq!(seal("")?,"");assert_eq!(open("")?,"");let val=uid();let c=seal(&val)?;assert_ne!(c,val);assert_eq!(val,open(&c)?);Ok(())}
