package com.barroute.app

import com.barroute.engine.model.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

import androidx.room.Room
import com.barroute.data.db.*
import com.barroute.data.prefs.AppPreferencesRepository
import com.barroute.data.crypto.KeyStoreCryptoManager
import com.barroute.data.repository.*
import com.barroute.data.seed.Seeds
import com.barroute.network.sync.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class SyncInteropTest{
    private val context get()=RuntimeEnvironment.getApplication()
    @Test fun migrateRealVersionOne()=runBlocking(Dispatchers.IO){
        val name="migration-"+newId()
        val schema=File("../core-data/schemas/com.barroute.data.db.BarRouteDatabase/1.json").readText().obj().mapAt("database")
        context.openOrCreateDatabase(name,0,null).use{db->
            for(t in schema.listAt("entities").map{it.jsonObject}){
                fun sql(v:JsonObject)=v.str("createSql").replace("\${TABLE_NAME}",t.str("tableName"))
                db.execSQL(sql(t))
                for(index in t.listAt("indices"))db.execSQL(sql(index.jsonObject))
            }
            db.execSQL("INSERT INTO characters(id,updatedAt,payload) VALUES('kept',42,'{}')")
            db.version=1
        }
        val db=Room.databaseBuilder(context,BarRouteDatabase::class.java,name).addMigrations(MIGRATION_1_2).build()
        try{
            assertEquals(2,db.openHelper.writableDatabase.version)
            db.openHelper.readableDatabase.query("SELECT updatedAt FROM characters WHERE id='kept'").use{assertTrue(it.moveToFirst());assertEquals(42,it.getInt(0))}
            assertTrue(db.syncDao().meta().isEmpty());assertTrue(db.syncDao().peers().isEmpty());assertTrue(db.syncDao().dead().isEmpty())
        }finally{db.close();context.deleteDatabase(name)}
    }
    @Test fun ghostStampAndDanglingMediaSafe()=runBlocking(Dispatchers.IO){
        val db=Room.inMemoryDatabaseBuilder(context,BarRouteDatabase::class.java).build()
        try{
            val repo=Repository(context,db,KeyStoreCryptoManager(),AppPreferencesRepository(context))
            repo.start()
            val missing=File(repo.root,"media/does_not_exist.png").path
            val card=CharacterCard(id=newId(),name="Dangling",avatarPath=missing,createdAt=now(),updatedAt=now())
            repo.update{put(card)}
            // Inject a ghost live stamp for a nonexistent card
            db.syncDao().putMeta(listOf(SyncMetaRow("characters","ghost-id",now(),"deadbeef")))
            val sync=SyncRepository(repo){false}
            sync.config=repo.prefs.flow.first()
            val peer=Peer(newId(),"Win","windows","127.0.0.1",47292)
            val pkt=sync.packet(peer,buildJsonObject{put("includePrefs",true)})
            // Ghost live stamp must NOT appear in outgoing meta
            assertNull(pkt.mapAt("meta").mapAt("characters")["ghost-id"])
            // Dangling missing avatarPath must become JsonNull instead of throwing or sending broken path
            val emittedCard=pkt.mapAt("entities").listAt("characters").first{it.jsonObject.str("id")==card.id}.jsonObject
            assertEquals(JsonNull,emittedCard["avatarPath"])
            // P0-2: corrupt backup ZIP must NOT delete existing installed extension directory
            val extDir=File(repo.root,"extensions/keep_me").apply{mkdirs()}
            val marker=File(extDir,"index.js").apply{writeText("ORIGINAL_EXTENSION")}
            val badZip=java.io.ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(badZip).use{z->
                fun add(name:String,txt:String){z.putNextEntry(java.util.zip.ZipEntry(name));z.write(txt.toByteArray());z.closeEntry()}
                add("manifest.json","""{"schema":1}""")
                add("preferences.json",encode(repo.prefs.flow.first().copy(installedExtensions=listOf(InstalledExtension("keep_me","Keep",jsEntry="index.js",localDir="extensions/keep_me")))))
                add("extensions/keep_me/index.js","CORRUPT_REPLACEMENT")
                // Missing prompt_presets.json & other tables -> restore must fail without deleting extDir!
            }
            assertTrue(runCatching{BackupRepository(repo).restore(badZip.toByteArray().inputStream())}.isFailure)
            assertEquals("ORIGINAL_EXTENSION",marker.readText())
        }finally{db.close()}
        Unit
    }
    @Test fun standalonePacketBuild()=runBlocking(Dispatchers.IO){
        val db=Room.inMemoryDatabaseBuilder(context,BarRouteDatabase::class.java).build()
        try{
            val repo=Repository(context,db,KeyStoreCryptoManager(),AppPreferencesRepository(context))
            repo.start()
            repo.update{addBundle(Seeds.demo(repo.root))}
            val sync=SyncRepository(repo){false}
            sync.config=repo.prefs.flow.first()
            val packet=sync.packet(Peer(newId(),"test","android","127.0.0.1",47292),buildJsonObject{put("includePrefs",true)})
            assertTrue(packet.mapAt("entities").listAt("characters").isNotEmpty())
        }finally{db.close()}
        Unit
    }
    @Test fun zipAndBothDirections()=runBlocking(Dispatchers.IO){
        val exe=System.getenv("BAR_ROUTE_INTEROP")?.let{File(it)}?:File("../desktop/src-tauri/target/debug/examples/interop.exe")
        org.junit.Assume.assumeTrue("interop.exe not built at ${exe.path}",exe.exists())
        val db=Room.inMemoryDatabaseBuilder(context,BarRouteDatabase::class.java).build()
        try{
            val repo=Repository(context,db,KeyStoreCryptoManager(),AppPreferencesRepository(context))
            repo.start()
            val demo=Seeds.demo(repo.root)
            repo.update{addBundle(demo)}
            val dir=File(repo.root,"extensions/bridge").apply{mkdirs()}
            val big="<script>"+"x".repeat(2700000)+"</script>"
            File(dir,"index.js").writeText(big)
            repo.prefs.change{it.copy(globalBgPath=demo.card.avatarPath,installedExtensions=listOf(InstalledExtension("bridge","Bridge",jsEntry="index.js",localDir=dir.path)))}
            val backup=BackupRepository(repo)
            val folder=File(repo.root,"fixture").apply{mkdirs()}
            File(folder,"in.zip").outputStream().use{backup.export(it,false)}
            val sync=SyncRepository(repo){false}
            val port=java.net.ServerSocket(0).use{it.localPort}
            sync.config=repo.prefs.flow.first().copy(syncPort=port)
            val peers=java.util.concurrent.ConcurrentHashMap<String,PeerKey>()
            // Robolectric has no AndroidKeyStore. Keep only ephemeral pairing credentials in memory.
            val storage=object:SyncStorage by sync{
                override suspend fun paired(id:String)=peers.getValue(id)
                override suspend fun add(peer:PeerKey){peers[peer.peer.deviceId]=peer}
                override suspend fun synced(peer:Peer,ts:Long){peers.computeIfPresent(peer.deviceId){_,p->p.copy(peer=peer.copy(lastSyncAt=ts))}}
            }
            val gate=Handshake(storage)
            val srv=LanSyncServer(gate)
            val process=ProcessBuilder(exe.absolutePath).redirectError(ProcessBuilder.Redirect.INHERIT).start()
            val reader=process.inputStream.bufferedReader(Charsets.UTF_8)
            val writer=process.outputStream.bufferedWriter(Charsets.UTF_8)
            fun command(x:String,check:Boolean=true):String{
                writer.write(x+"\n");writer.flush()
                val result=reader.readLine()?:error("Windows interop failed at "+x.substringBefore(' '))
                if(check)assertEquals("ok",result)
                return result
            }
            try{
                val header=reader.readLine()?:error("Windows interop exited before handshake header")
                val (remotePort,code)=header.split(' ')
                command("zip ${folder.absolutePath}")
                File(folder,"out.zip").inputStream().use{backup.restore(it)}
                assertEquals("回程",repo.current.cards.first().name)
                assertEquals(big,File(repo.prefs.flow.first().installedExtensions.first().localDir,"index.js").readText())
                assertTrue(File(repo.prefs.flow.first().globalBgPath!!).length()>0)
                assertTrue(repo.current.scripts.isNotEmpty()&&repo.current.books.isNotEmpty())
                srv.start(port)
                val client=LanSyncClient(storage)
                client.pair("127.0.0.1:$remotePort",code)
                val id=peers.keys.first()
                fun localName()=repo.current.cards.first().name
                suspend fun rename(name:String,desc:String="short"){repo.update{put(cards.first().copy(name=name,description=desc,updatedAt=now()))}}
                command("clear")
                rename("android",big)
                client.sync(id,"PUSH");command("check android");command("large")
                command("name host")
                client.sync(id,"PULL")
                assertEquals("host",localName());assertEquals(big,repo.current.cards.first().description)
                command("busy yes")
                assertEquals("GENERATION_IN_PROGRESS",runCatching{client.sync(id)}.exceptionOrNull()?.message)
                command("busy no")
                command("add");rename("merge")
                client.sync(id);command("check merge")
                assertTrue(repo.current.collections.any{it.id=="from-win"})
                val watcher=launch{client.watch(id,{},{})}
                delay(850)
                val start=System.nanoTime()
                command("name realtime")
                withTimeout(5000){repo.state.filterNotNull().first{it.cards.first().name=="realtime"}}
                val ms=(System.nanoTime()-start)/1000000
                println("Rust to Android WS ms=$ms");assertTrue(ms<5000)
                watcher.cancelAndJoin()
                command("pair 127.0.0.1:$port ${gate.issue()}")
                command("name reverse");command("sync PUSH");assertEquals("reverse",localName())
                rename("pull");command("sync PULL");command("check pull")
                command("sync MERGE");command("watch");delay(850)
                val start2=System.nanoTime()
                rename("realtime2")
                withTimeout(5000){while(command("has realtime2",false)!="true")delay(40)}
                val ms2=(System.nanoTime()-start2)/1000000
                println("Android to Rust WS ms=$ms2");assertTrue(ms2<5000)
                writer.write("quit\n");writer.flush()
                assertEquals(0,process.waitFor())
            }finally{process.destroyForcibly();srv.stop()}
        }catch(e:Throwable){
            db.close()
            throw e
        }
        db.close()
        Unit
    }
}
