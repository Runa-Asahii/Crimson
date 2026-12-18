use crate::*;
pub async fn command(sync:Arc<sync::Sync>,op:&str,v:V)->Result<V>{sync.command(op.trim_start_matches("sync."),v).await}
