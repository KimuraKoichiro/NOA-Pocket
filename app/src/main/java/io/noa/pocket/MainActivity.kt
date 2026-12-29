package io.noa.pocket

import android.app.*
import android.content.*
import android.graphics.BitmapFactory
import android.hardware.input.InputManager
import android.media.*
import android.net.Uri
import android.os.*
import android.view.*
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.*
import java.io.*
import java.util.Date
import java.util.Locale

class MainActivity:ComponentActivity(),InputManager.InputDeviceListener {
    private val lib by lazy{Library(filesDir)}
    private val engine=Engine{t->ui{busy=false;message(t.message?:t.toString());if(page==6)menu()}}
    private var release by mutableStateOf<Release?>(null)
    private var downloadPercent by mutableIntStateOf(0)
    private var busy by mutableStateOf(true)
    private var pages by mutableStateOf(listOf(1))
    private val page get()=pages.last()
    private var games by mutableStateOf(listOf<Game>())
    private var selected by mutableStateOf<Game?>(null)
    private var global by mutableStateOf<Options>(emptyMap())
    private val prefs get()=global+selected?.info.orEmpty()
    private var running by mutableStateOf(false)
    private var recording by mutableStateOf(false)
    private val captures get()=filesDir.resolve("captures")
    private var recordingFile:File?=null
    private var fast by mutableStateOf(false)
    private var confirm by mutableStateOf<Pair<String,()->Unit>?>(null)
    private var proposal by mutableStateOf<Vault?>(null)
    private var choices by mutableStateOf(listOf<Pair<String,ByteArray>>())
    private var pending by mutableStateOf<File?>(null)
    private var address by mutableIntStateOf(0)
    private var search=Search()
    private var width by mutableIntStateOf(1)
    private var signed by mutableStateOf(false)
    private var radix by mutableIntStateOf(16)
    private var learn by mutableIntStateOf(-1)
    private var inputName by mutableStateOf("")
    private var pickerAction="rom"
    private var output="backup"
    private var folderAction="library"
    private var background=false
    private val audio by lazy{getSystemService(AudioManager::class.java)}
    private val focus by lazy{AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
        .setOnAudioFocusChangeListener{if(it<0&&page==6)menu()}.build()}
    private val inputs by lazy{getSystemService(InputManager::class.java)}
    private fun ui(block:()->Unit)=runOnUiThread(block)
    private fun message(text:String)=Toast.makeText(this,text,Toast.LENGTH_LONG).show()
    private fun work(block:()->Unit){
        if(busy)return
        busy=true
        engine.submit{try{block()}finally{ui{busy=false}}}
    }
    private fun refresh(id:String?=selected?.id,after:()->Unit={}){
        val list=lib.games()
        val settings=lib.settings.settings()
        ui{
            global=settings;games=list;selected=list.find{it.id==id}
            engine.options=prefs
            after()
        }
    }
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        enableEdgeToEdge()
        inputs.registerInputDeviceListener(this,null)
        inputName=inputs.inputDeviceIds.toList().mapNotNull{inputs.getInputDevice(it)}.firstOrNull{it.supportsSource(InputDevice.SOURCE_GAMEPAD)}?.name.orEmpty()
        engine.submit{refresh(null){pages=listOf(if(global["setup"]=="1")1 else 38);busy=false}}
        setContent{App()}
    }
    override fun onResume(){super.onResume();background=false}
    override fun onPause(){
        background=true
        if(page==6)menu()
        if(running)engine.submit{if(engine.handle!=0L)engine.save(0)}
        super.onPause()
    }
    override fun onDestroy(){
        inputs.unregisterInputDeviceListener(this)
        engine.submit{engine.close()}
        engine.worker.shutdown()
        super.onDestroy()
    }
    private fun go(n:Int){pages=pages+n}
    private fun home(n:Int=1){selected=null;pages=listOf(n);engine.options=global}
    private fun back(){
        learn=-1
        when{
            page==6->menu()
            page==7->resumeGame()
            pages.size>1->{pages=pages.dropLast(1);if(page in listOf(1,2,33))selected=null}
            page!=1&&page!=38->home()
            else->finish()
        }
    }
    private fun set(k:String,v:String,common:Boolean=false){
        val game=if(common)null else selected
        if(game==null){
            global=global+(k to v)
            val snapshot=global
            engine.submit{lib.settings.store(snapshot)}
        }else{
            selected=Game(game.dir,game.info+(k to v))
            games=games.map{if(it.id==game.id)selected!! else it}
            engine.submit{game.change(k to v)}
        }
        engine.options=prefs
    }
    private val ja get()=(global["lang"]?:Locale.getDefault().language)=="ja"
    private fun l(j:String,en:String)=if(ja)j else en
    private fun ask(text:String,action:()->Unit){confirm=text to action}
    private fun menu(){
        if(page!=6)return
        engine.touch=0;engine.external=0
        engine.submit{engine.pause();engine.battery()}
        audio.abandonAudioFocusRequest(focus)
        go(7)
    }
    private fun resumeGame(){
        if(background)return
        pages=pages.takeWhile{it!=6}+6
        engine.options=prefs
        audio.requestAudioFocus(focus)
        engine.submit{engine.play()}
    }
    private fun launch(g:Game,resume:Boolean=false,v:Vault=g.current)=work{
        engine.open(g,v,resume)
        ui{
            search=Search();fast=false;running=true
            if(background){go(6);go(7)}else resumeGame()
        }
    }
    private fun quit()=work{
        val game=Game(engine.game!!.dir)
        val version=engine.vault!!
        engine.close()
        try{writeAlongside(game,version)}catch(e:Exception){
            ui{message(l("内部保存済み。外部書き出し失敗","Saved internally. External export failed")+" · "+e.message)}
        }
        refresh{recording=false;running=false;pages=listOf(1,3)}
    }
    private fun toggle(){fast=!fast;engine.turbo=fast}
    private val keymap=listOf(96,97,109,108,22,21,19,20,103,102,110,99)
    override fun onKeyDown(keyCode:Int,event:KeyEvent)=controller(event)||super.onKeyDown(keyCode,event)
    override fun onKeyUp(keyCode:Int,event:KeyEvent)=controller(event)||super.onKeyUp(keyCode,event)
    private fun controller(e:KeyEvent):Boolean{
        val key="key.${e.device?.descriptor}.${e.keyCode}"
        if(learn>=0&&e.action==0){set(key,learn.toString());learn=-1;return true}
        if(page==6){
            val i=prefs[key]?.toIntOrNull()?:keymap.indexOf(e.keyCode)
            if(i in 0..11){
                if(i<10)engine.external=if(e.action==0)engine.external or (1 shl i) else engine.external and (1 shl i).inv()
                else if(e.action==0&&e.repeatCount==0){if(i==10)menu() else toggle()}
                return true
            }
        }
        return false
    }
    override fun dispatchGenericMotionEvent(e:MotionEvent):Boolean{
        if(page==6&&e.isFromSource(InputDevice.SOURCE_JOYSTICK)){
            engine.external=(engine.external and 240.inv()) or direction(e.x,e.y,.25f) or direction(e.getAxisValue(15),e.getAxisValue(16),.25f)
            return true
        }
        return super.dispatchGenericMotionEvent(e)
    }
    override fun onInputDeviceChanged(i:Int){engine.external=0;inputName=inputs.getInputDevice(i)?.takeIf{it.supportsSource(InputDevice.SOURCE_GAMEPAD)}?.name.orEmpty()}
    override fun onInputDeviceAdded(i:Int)=onInputDeviceChanged(i)
    override fun onInputDeviceRemoved(i:Int){engine.external=0;inputName=""}
    private fun read(uri:Uri,max:Int):ByteArray=contentResolver.openInputStream(uri)!!.use{
        it.readNBytes(max+1).also{bytes->require(bytes.size<=max)}
    }
    private val pick=registerForActivityResult(OpenDocument()){uri->
        if(uri!=null)work{
            val file=DocumentFile.fromSingleUri(this,uri)!!
            val g=selected
            when(pickerAction){
                "backup"->{
                    val stage=lib.stage(contentResolver.openInputStream(uri)!!)
                    ui{pending=stage;go(35)}
                }
                "image"->{
                    val bytes=read(uri,8000000)
                    val opts=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                    BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts)
                    require(opts.outWidth in 1..4096&&opts.outHeight in 1..4096)
                    g!!.dir.resolve("cover").publish(bytes)
                    g.change("cover" to uid());refresh()
                }
                "save"->resolve(g!!,listOf((file.name?:"?") to read(uri,131072)))
                "code"->{val code=read(uri,4096).decodeToString();ui{set("draft",code)}}
                else->{importRom(file,if(pickerAction=="update")g else null);refresh()}
            }
        }
    }
    private fun writeAlongside(g:Game,v:Vault){
        val cfg=global+g.info
        if(cfg["alongside"]!="1")return
        val bytes=v.read()
        if(bytes.isEmpty())return
        val uri=Uri.parse(g.info.getValue("tree"))
        val parent=DocumentFile.fromTreeUri(this,uri)!!
        val filename=v.meta.getValue("file")
        val original=parent.findFile(filename)?:error("ROM folder / $filename")
        check(read(original.uri,33554432).sha()==v.meta["sha"])
        val prefix=filename.dropLast(4)
        val types=if(cfg["both"]=="0")listOf(cfg["format"]?:"sav")else listOf("sav","srm")
        for(ext in types){
            val base="$prefix.$ext"
            val old=parent.findFile(base)
            if(old!=null&&read(old.uri,131072).contentEquals(bytes))continue
            val name=if(old==null)base else "$prefix.NOA-${bytes.sha().take(16)}.$ext"
            val prior=parent.findFile(name)
            if(prior!=null){check(read(prior.uri,131072).contentEquals(bytes));continue}
            val dest=checkNotNull(parent.createFile("application/octet-stream",name))
            check(dest.uri!=original.uri && dest.uri!=old?.uri)
            check(contentResolver.openInputStream(dest.uri)!!.use{it.read()} == -1)
            contentResolver.openOutputStream(dest.uri,"w")!!.use{it.write(bytes)}
            check(read(dest.uri,131072).contentEquals(bytes))
        }
    }
    private fun imports(g:Game)=g.dir.resolve("imports").listFiles().orEmpty().filter{it.resolve("label").isFile}.map{
        it.resolve("label").readText() to it.resolve("raw").readBytes()
    }
    private fun choose(mode:String){pickerAction=mode;pick.launch(arrayOf(if(mode=="image")"image/*" else "*/*"))}
    private val tree=registerForActivityResult(OpenDocumentTree()){uri->
        if(uri!=null){
            try{
                val grant=Intent.FLAG_GRANT_READ_URI_PERMISSION
                contentResolver.takePersistableUriPermission(uri,if(folderAction=="publish")grant or Intent.FLAG_GRANT_WRITE_URI_PERMISSION else grant)
            }catch(e:SecurityException){message(e.toString());return@registerForActivityResult}
            if(folderAction=="publish"){
                set("tree",uri.toString());set("alongside","1")
                val game=selected!!
                work{writeAlongside(game,game.current)}
                return@registerForActivityResult
            }
            if(folderAction=="project")set("alongside","0")
            set("tree",uri.toString(),folderAction=="library")
            scan(uri,if(folderAction=="library")null else selected)
        }
    }
    private fun folder(mode:String){folderAction=mode;tree.launch(null)}
    private fun scan(uri:Uri,g:Game?)=work{
        fun visit(parent:DocumentFile,depth:Int){
            require(depth<48)
            val files=parent.listFiles()
            for(f in files){
                if(f.isDirectory&&!f.name.equals("Archive",true))visit(f,depth+1)
                if(f.isFile&&f.name?.endsWith(".gba",true)==true)importRom(f,g,files)
            }
        }
        visit(DocumentFile.fromTreeUri(this,uri)!!,0)
        refresh()
    }
    private fun importRom(file:DocumentFile,target:Game?,siblings:Array<DocumentFile> = emptyArray()){
        val bytes=read(file.uri,33554432)
        val name=file.name!!
        val (base,detected)=identify(name)
        val version=target?.info?.get("rule")?.let{versionFromRule(name,it)?:"?"}?:detected
        val meta=inspect(name,bytes)+mapOf("uri" to file.uri.toString(),"version" to version)
        val games=lib.games()
        val existing=games.find{g->g.versions().any{it.meta["sha"]==meta["sha"]}}
        if(existing!=null&&siblings.isEmpty())return
        val known=existing?:target?:games.find{it.info["base"]==base}
        val game=known?:Game(lib.root.resolve(uid()))
        val v=game.add(bytes,meta)
        if(known==null||existing!=null){
            val g=existing?:game.change("active" to v.dir.name,"title" to base,"base" to base)
            if("cover" !in g.info){
                val cover=siblings.firstOrNull{it.name?.substringBeforeLast('.') in listOf(base,name.dropLast(4))&&it.name?.substringAfterLast('.')?.lowercase() in listOf("png","jpg","webp")}
                if(cover!=null)runCatching{
                    val image=read(cover.uri,8000000)
                    val opts=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                    BitmapFactory.decodeByteArray(image,0,image.size,opts)
                    require(opts.outWidth in 1..4096&&opts.outHeight in 1..4096)
                    g.dir.resolve("cover").publish(image);g.change("cover" to uid())
                }
            }
            val saves=siblings.filter{f->f.name?.substringBeforeLast('.') in listOf(base,name.dropLast(4))&&f.name?.substringAfterLast('.')?.lowercase() in listOf("sav","srm")}
            for(f in saves){
                val data=read(f.uri,131072)
                val dest=g.dir.resolve("imports").resolve(data.sha())
                dest.resolve("raw").publish(data)
                dest.resolve("label").publish("${f.name} · ${Date(f.lastModified())}".toByteArray())
            }
        }
    }
    private fun resolve(g:Game,sources:List<Pair<String,ByteArray>>){
        val current=g.current.read()
        val list=sources+if(current.isEmpty())emptyList() else listOf("NOA" to current)
        list.forEach{g.dir.resolve("protected").resolve(it.second.sha()).publish(it.second)}
        ui{choices=list;go(16)}
    }
    private val export=registerForActivityResult(CreateDocument("application/octet-stream")){uri->
        if(uri!=null)work{
            contentResolver.openOutputStream(uri,"wt")!!.use{
                when(output){
                    "backup"->lib.pack(it)
                    "png"->it.write(engine.png())
                    "movie"->recordingFile!!.inputStream().use{source->source.copyTo(it)}
                    else->it.write(selected!!.current.read().also{b->require(b.isNotEmpty())})
                }
            }
            ui{message("OK")}
        }
    }
    private fun send(mode:String,name:String){output=mode;export.launch(name)}
    private val jp="・|ゲーム|履歴|ゲーム詳細|ゲーム個別設定|起動方法|プレイ|一時停止|設定|ROMフォルダ|ROM履歴|ROM更新確認|互換性確認|復元|セーブステート|通常セーブ|セーブの選択|筐体スキン|ボタン配置|入力・振動|コントローラー|倍速|画質|音声|パフォーマンス|画像|チート|チート追加|開発者|メモリ検索|メモリエディタ|ROM情報|フレーム操作|データ|バックアップ|復元|Google Drive|ゲーム削除|ようこそ|セットアップ|コア管理|コア更新|アプリ更新|言語・テーマ|アプリ情報".split("|")
    private val en="・|Games|History|Details|Game settings|Launch|Play|Paused|Settings|ROM folders|Versions|Compare ROMs|Compatibility|Rollback|Save states|Battery saves|Select save|Shell|Layout|Controls|Controller|Turbo|Video|Audio|Performance|Images|Cheats|New cheat|Developer|Search RAM|Edit RAM|ROM info|Frame advance|Data|Backup|Restore|Google Drive|Remove game|Welcome|Setup|Cores|Core update|App update|Language & theme|About".split("|")
    private fun title(n:Int)=(if(ja)jp else en)[n]
    @Composable private fun Action(text:String,enabled:Boolean=true,f:()->Unit){
        FilledTonalButton(onClick=f,enabled=enabled,modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(16.dp)){
            Text(text,Modifier.padding(vertical=5.dp),fontSize=16.sp)
        }
    }
    @Composable private fun links(vararg ids:Int){ids.forEach{n->Action(title(n)){go(n)}}}
    @Composable private fun cycle(key:String,name:String,items:List<String>,values:List<String> = items.indices.map{it.toString()},common:Boolean=false){
        val i=values.indexOf(prefs[key]).coerceAtLeast(0)
        Action("$name   ·   ${items[i]}"){set(key,values[(i+1)%items.size],common)}
    }
    @Composable private fun flag(key:String,name:String,default:Boolean=false){
        val checked=(prefs[key]?:(if(default)"1" else "0"))=="1"
        Row(Modifier.fillMaxWidth().padding(8.dp),verticalAlignment=Alignment.CenterVertically){
            Text(name,Modifier.weight(1f));Switch(checked,{set(key,if(it)"1" else "0")})
        }
    }
    @Composable private fun range(key:String,name:String,start:Float,limits:ClosedFloatingPointRange<Float>){
        val v=prefs[key]?.toFloatOrNull()?:start
        Text("$name   %.2f".format(v));Slider(v,{set(key,it.toString())},valueRange=limits)
    }
    @Composable private fun field(label:String,initial:String="",save:(String)->Unit){
        var value by remember(initial){mutableStateOf(initial)}
        OutlinedTextField(value,{value=it},label={Text(label)},modifier=Modifier.fillMaxWidth())
        Action(l("適用","Apply"),value.isNotBlank()){save(value.trim())}
    }
    @Composable private fun <T> load(id:Any?,get:()->T,show:@Composable (T)->Unit){
        var result by remember(id){mutableStateOf<Result<T>?>(null)}
        LaunchedEffect(id){result=withContext(Dispatchers.IO){runCatching(get)}}
        result?.let{if(it.isSuccess)show(it.getOrThrow())else Text(it.exceptionOrNull().toString())}
    }
    @Composable private fun App(){
        val dark=when(global["theme"]){"1"->false;"2"->true;else->isSystemInDarkTheme()}
        MaterialTheme(colorScheme=if(dark)darkColorScheme(primary=Color(0xffcbbaff))else lightColorScheme(primary=Color(0xff5739ae),secondaryContainer=Color(0xffede9fb))){
            BackHandler{if(!busy)back()}
            val barColor=if(page==6) shellColor() else MaterialTheme.colorScheme.background
            val darkIcons=barColor.luminance() > 0.179f
            val controller=remember(window){WindowCompat.getInsetsController(window,window.decorView)}
            SideEffect {
                controller.isAppearanceLightStatusBars=darkIcons
                controller.isAppearanceLightNavigationBars=darkIcons
            }
            Box(Modifier.fillMaxSize().background(barColor).safeDrawingPadding()){
                Surface(Modifier.fillMaxSize()){
                    if(page==6)Play() else Column(Modifier.fillMaxSize()){
                        Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically){
                            if(pages.size>1)TextButton({back()}){Text("‹",fontSize=30.sp)}
                            Column{
                                Text("NOA   /   POCKET",fontWeight=FontWeight.Black,letterSpacing=2.sp,color=MaterialTheme.colorScheme.primary,fontSize=12.sp)
                                Text(title(page),style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold)
                            }
                        }
                        key(page,selected?.id){
                            Box(Modifier.weight(1f).padding(horizontal=18.dp)){
                                if(page==1||page==2)Grid() else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                                    Body()
                                    Spacer(Modifier.height(24.dp))
                                }
                            }
                        }
                        if(!running&&pages.first()!=38)NavigationBar{
                            listOf(1,2,33,8).forEachIndexed{i,n->NavigationBarItem(pages.first()==n,{home(n)},icon={Text(listOf("▦","◷","▤","⚙")[i],fontSize=24.sp)},label={Text(title(n))})}
                        }
                    }
                }
                if(busy)Box(Modifier.matchParentSize().background(Color.Black.copy(.22f)).clickable{},contentAlignment=Alignment.Center){CircularProgressIndicator()}
            }
            confirm?.let{(s,f)->AlertDialog(onDismissRequest={confirm=null},text={Text(s)},confirmButton={TextButton({confirm=null;f()}){Text("OK")}},dismissButton={TextButton({confirm=null}){Text(l("キャンセル","Cancel"))}})}
        }
    }
    @Composable private fun Grid(){
        var query by remember{mutableStateOf("")}
        Column{
            if(page==1){
                OutlinedTextField(query,{query=it},label={Text(l("ゲームを検索","Find a game"))},modifier=Modifier.fillMaxWidth(),singleLine=true)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                    TextButton({choose("rom")}){Text("+ ROM")}
                    TextButton({go(9)}){Text(title(9))}
                    TextButton({set("sort",if(global["sort"]=="1")"0" else "1")}){Text(if(global["sort"]=="1")"◷" else "A–Z")}
                }
            }
            val list=games.filter{it.info["hidden"]!="1"&&it.title.contains(query,true)&&(page==1||"last" in it.info)}
            if(list.isEmpty())Text(l("プレイする .gba ファイルを追加してください。","Add a .gba file to start playing."),Modifier.padding(vertical=30.dp))
            LazyVerticalGrid(GridCells.Adaptive(140.dp),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(16.dp)){
                items(if(page==2||global["sort"]=="1")list.sortedByDescending{it.info["last"]}else list.sortedBy{it.title},key={it.id}){g->
                    Card(onClick={selected=g;go(3)}){
                        Box(Modifier.fillMaxWidth().aspectRatio(1f).background(Color(android.graphics.Color.parseColor(shells[(g.id.hashCode() and 255)%10]))),contentAlignment=Alignment.Center){
                            Text(g.title.take(2).uppercase(),fontSize=38.sp,fontWeight=FontWeight.Black,color=Color.White)
                            if("cover" in g.info)load(g.info["cover"],{BitmapFactory.decodeFile(g.dir.resolve("cover").path,BitmapFactory.Options().apply{inSampleSize=2})}){b->if(b!=null)Image(b.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)}
                        }
                        Text(g.title,Modifier.padding(12.dp),fontWeight=FontWeight.Bold)
                        if(page==2)Text("${Date(g.info.getValue("last").toLong())}\n${g.info.getValue("time").toLong()/1000} s",Modifier.padding(8.dp))
                    }
                }
            }
        }
    }
    @Composable private fun Controls(edit:Boolean=false){
        val cfg=if(!edit&&prefs["autoHide"]=="1"&&inputName.isNotEmpty())prefs+("hide" to "1") else prefs
        AndroidView(factory={Pad(it)},modifier=Modifier.fillMaxSize(),update={pad->
            pad.prefs=cfg;pad.active=fast
            pad.onKeys={engine.touch=it}
            pad.onAction={if(it==11)toggle()else menu()}
            pad.onMove=if(edit)({i,x,y->set("x$i","$x");set("y$i","$y")})else null
            pad.invalidate()
        })
    }
    private fun shellColor()=Color(android.graphics.Color.parseColor(prefs["shell"]?:shells.first()))

    @Composable private fun Play(){
        val cfg=prefs
        val shell=shellColor()
        val ink=if(shell.luminance()>.179f)Color.Black else Color.White
        val rim=lerp(shell,Color.Black,.30f)
        val light=lerp(shell,Color.White,if(cfg["finish"]=="1").10f else .28f)
        val border=RoundedCornerShape(22.dp)
        Column(Modifier.fillMaxSize().background(rim)){
            // Matching panel heights keep the hinge centered within the safe area.
            BoxWithConstraints(
                Modifier.fillMaxWidth().weight(1f)
                    .background(Brush.verticalGradient(listOf(light,shell,light,shell)),border)
                    .border(1.dp,light,border),
                contentAlignment=Alignment.Center
            ){
                val trim=minOf(maxWidth*.027f,maxHeight*.04f)
                val lcdWidth=minOf(maxWidth*.89f,maxHeight*1.12f)
                Column(horizontalAlignment=Alignment.CenterHorizontally){
                    Box(Modifier.background(Color(0xff121216),RoundedCornerShape(trim*1.7f)).padding(trim)){
                        AndroidView(factory={Display(it)},modifier=Modifier.width(lcdWidth).aspectRatio(1.5f),update={
                            it.filter=cfg["filter"]?:"0";it.lcd=cfg["lcd"]?:"0";engine.screen=it
                        })
                        if(cfg["fps"]=="1"){
                            var stats by remember{mutableStateOf("")}
                            LaunchedEffect(Unit){while(true){delay(1000);stats=engine.speedText}}
                            Text(stats,color=Color.White,modifier=Modifier.background(Color.Black))
                        }
                    }
                    val trial=!selected?.info?.get("trial").isNullOrBlank()
                    val legend=when{
                        trial&&recording->"● REC   ·   "+l("仮更新中","Trial")
                        trial->l("仮更新中","Trial")
                        recording->"● REC"
                        else->"NOA POCKET"
                    }
                    Text(legend,Modifier.padding(top=trim),color=ink.copy(alpha=if(trial||recording)1f else .65f),
                        fontSize=13.sp,letterSpacing=if(trial)1.sp else 3.sp,fontWeight=FontWeight.Bold,maxLines=1)
                }
            }
            val barrel=Brush.verticalGradient(listOf(shell,light,lerp(light,Color.White,.6f),shell,rim))
            Row(Modifier.fillMaxWidth().height(22.dp).padding(horizontal=4.dp,vertical=1.dp),
                horizontalArrangement=Arrangement.spacedBy(2.dp)){
                listOf(1f,2.2f,1f).forEach{part->
                    Spacer(Modifier.weight(part).fillMaxHeight().background(barrel,RoundedCornerShape(5.dp)))
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f)){Controls()}
        }
        DisposableEffect(Unit){onDispose{engine.screen=null}}
    }
    @Composable private fun Body(){
        val g=selected
        when(page){
            8->links(9,15,17,18,19,20,21,22,23,24,28,40,42,43,44)
            9->{
                Text(global["tree"]?:l("未登録","No folder"))
                Action(title(9)){folder("library")}
                global["tree"]?.let{Action(l("再検索","Scan")){scan(Uri.parse(it),null)}}
                Action("+ ROM"){choose("rom")}
            }
            15->{
                cycle("format",l("形式","Format"),listOf(".sav",".srm"),listOf("sav","srm"))
                flag("both",l("両形式で保存","Save both"),true)
                cycle("interval",l("自動保存（秒）","Auto state (s)"),listOf("60","120","300","30"),listOf("60","120","300","30"))
                if(g!=null&&!running){
                    Action(l("ROMと同じフォルダへ終了時に書き出す","Export beside ROM on quit")){
                        ask(l("現在のROMを含むフォルダを選択してください。既存の異なるセーブは保持し、別名で保存します。","Choose the current ROM folder. Different existing saves are kept and new files use a hash suffix.")){folder("publish")}
                    }
                    if(g.info["alongside"]=="1")Action(l("外部保存を停止","Stop external writes")){set("alongside","0")}
                    Action(l("取り込み","Import")){choose("save")}
                    load(g.id,{
                        imports(g)
                    }){list->if(list.isNotEmpty())Action(l("検出したセーブ","Detected saves")){work{resolve(g,list)}}}
                    listOf("sav","srm").forEach{Action("Export .$it"){send(it,g.title+"."+it)}}
                    load(g.info,{g.current.saves()}){list->list.forEach{folder->
                        Action("↶ "+Date(folder.name.toLong())){work{resolve(g,listOf(folder.name to g.current.read(folder)))}}
                    }}
                }
            }
            in 17..24,43->Settings()
            28->{
                if(!running)flag("dev",l("開発者モード","Developer mode"))
                if(global["dev"]=="1"&&running)links(29,30,31,32)
            }
            25->Capture()
            36->Cloud()
            33->{
                load(pages,{lib.root.walk().filter{it.isFile}.groupBy{it.extension}.mapValues{e->e.value.sumOf{it.length()}}}){
                    Text(lib.root.path)
                    it.forEach{(k,v)->Text("${k.ifBlank{"Data"}}   ·   $v B")}
                }
                links(25,34,36)
                Action(title(35)){choose("backup")}
                load(Unit,{lib.previous()}){prev->if(prev!=null)Action(l("復元前に戻す","Undo restore")){ask(prev.name){work{lib.activate(prev);refresh(null){home()}}}}}
                games.filter{it.info["hidden"]=="1"}.forEach{hidden->Action("+ "+hidden.title){work{hidden.change("hidden" to "0");refresh()}}}
            }
            34->{
                load(Unit,{lib.root.walk().filter{it.isFile}.sumOf{it.length()}}){bytes->
                    Text(l("ROM、セーブ、設定、履歴を含みます。","Includes ROMs, saves, preferences and history.")+" $bytes B")
                    Action("ZIP · SHA-256"){send("backup","NOA-${stamp()}.zip")}
                }
            }
            35->pending?.let{dest->
                load(dest,{dest.listFiles().orEmpty().filter{it.isDirectory}.map{Game(it).title}}){names->
                    Text("SHA-256 ✓\n"+names.joinToString("\n"))
                    Text(l("現在のライブラリは別に保持します。","The current library will be kept separately."))
                    Action(title(35)){ask(l("ライブラリを切り替えますか？","Switch libraries?")){work{lib.activate(dest);refresh(null){home()}}}}
                }
            }
            38->{
                Spacer(Modifier.height(42.dp))
                Text("NOA\nPocket",fontSize=65.sp,lineHeight=66.sp,fontWeight=FontWeight.Black,color=MaterialTheme.colorScheme.primary)
                Text(l("自分のGBAソフトをポケットに。","Your GBA library, in your pocket."))
                Text(l("ROMとBIOSは含まれていません。","No ROM or BIOS included."))
                links(39)
            }
            39->{
                links(43,9,17,19,15,36)
                Action(l("ライブラリへ","Open library")){set("setup","1");home()}
            }
            40,41->{
                Text("mGBA ${engine.core.version()} · GBA · API 1\n"+Build.SUPPORTED_ABIS.joinToString())
                if(page==40)links(41)else{
                    Text(l("コアは署名済みのアプリに同梱します。","The core ships with the signed app."))
                    links(42)
                }
            }
            42->{
                Action(l("更新を確認","Check for updates")){work{
                    val result=latest()
                    ui{release=result;if(result==null)message(l("最新版です","Up to date"))}
                }}
                release?.let{r->
                    Text(r.apk+"\n"+r.notes)
                    Text("$downloadPercent %")
                    Action(l("検証してインストール","Verify & install")){work{
                        val path=download(r){pct->ui{downloadPercent=pct}}
                        val uri=androidx.core.content.FileProvider.getUriForFile(this,"$packageName.files",path)
                        ui{ask("SHA-256 ✓  ·  ${r.apk}"){
                            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                        }}
                    }}
                }
                Text("NOA Pocket "+BuildConfig.VERSION_NAME)
                Action("GitHub Releases"){startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/KimuraKoichiro/NOA-Pocket/releases")))}
            }
            44->{
                Text("NOA Pocket "+BuildConfig.VERSION_NAME+"\nmGBA 0.10.5 · © Jeffrey Pfau · MPL 2.0\nhttps://github.com/mgba-emu/mgba/tree/0.10.5")
                load(Unit,{listOf("THIRD_PARTY_NOTICES","MPL.txt","inih.txt","LGPL-2.1","Apache-2.0").map{name->assets.open(name).bufferedReader().use{it.readText()}}}){docs->docs.forEach{doc->doc.chunked(3000).forEach{Text(it)}}}
            }
            else->if(g!=null)GamePage(g)
        }
    }
    @Composable private fun GamePage(g:Game){
        val trial=g.info["trial"].orEmpty()
        val v=if(running)engine.vault?:g.current else g.current
        Text(g.title,fontSize=22.sp,fontWeight=FontWeight.Bold)
        if(trial.isNotBlank())Text(l("仮更新中","Trial in progress"))
        when(page){
            3->{
                Button({go(5)},Modifier.fillMaxWidth()){Text(l("プレイ","Play"))}
                if(trial.isNotEmpty()){
                    Action(l("仮更新を確定","Confirm trial")){ask(g.title){work{g.change("trial" to "");refresh()}}}
                    Action(title(13)){proposal=Vault(g.dir.resolve(trial));go(13)}
                }
                links(4,10,14,15,26,31)
                field(l("タイトル","Title"),g.title){set("title",it)}
                Action(l("パッケージ画像","Set cover")){choose("image")}
                links(37)
            }
            4->links(17,18,19,20,21,22,23,24,15)
            5->{
                load(g.info,{if(v.saves().isEmpty())imports(g)else emptyList()}){sources->
                    if(sources.isNotEmpty()){
                        Text(l("既存のセーブを検出しました。通常起動前に内容を確認してください。","Saves found. Review before starting fresh."))
                        Action(title(16)){work{resolve(g,sources)}}
                    }
                }
                load(v.dir,{v.dir.resolve("slot0").exists()}){if(it)Action(l("続きから","Continue")){launch(g,true)}}
                Action(l("通常起動","Boot ROM")){launch(g)}
                links(15)
            }
            7->{
                Action(l("ゲームに戻る","Resume")){resumeGame()}
                links(14,26,25,4)
                if(global["dev"]=="1")links(28)
                Action(l("リセット","Reset")){ask("Reset?"){work{engine.battery();engine.core.reset(engine.handle)}}}
                Action(l("終了して保存","Save and quit")){quit()}
            }
            10->{
                Action("+ ROM"){choose("update")}
                field(l("命名規則","Naming rule"),g.info["rule"]?:"{game}_{version}.gba"){value->runCatching{versionFromRule("test.gba",value);set("rule",value)}.onFailure{message("{game}_{version}.gba")}}
                Action(l("プロジェクトフォルダ","Project folder")){folder("project")}
                g.info["tree"]?.let{Action(l("更新を確認","Scan for updates")){scan(Uri.parse(it),g)}}
                load(games to busy,{g.versions().map{it to it.meta}}){list->list.forEach{(item,m)->
                    Text("${if(item.dir==v.dir)"● " else ""}${m["file"]}\n${m["sha"]?.take(16)} · ${item.dir.name.take(6)}")
                    if(item.dir!=v.dir&&trial.isEmpty()){
                        Action(title(11)){proposal=item;go(11)}
                        Action(l("この版でプレイ","Play version")){launch(g,v=item)}
                        Action(title(13)){proposal=item;go(13)}
                    }
                }}
            }
            11,12,13->proposal?.let{candidate->
                load(candidate.dir,{v.meta to candidate.meta}){(a,b)->
                    listOf("file","version","code","type","RTC","sha").forEach{Text("$it\n${a[it]} → ${b[it]}")}
                    val cmp=compareVersions(b.getValue("version"),a.getValue("version"))
                    Text(when{cmp==null->l("版番号不明","Unknown version");cmp>0->l("新版","Newer");cmp<0->l("旧版","Older");else->l("同一番号","Same version")})
                    when(page){
                        11->links(12)
                        12->{
                            Text(l("互換性は判定不能です。複製セーブで120フレーム試験後、仮更新します。","Compatibility unknown. Probe a copy for 120 frames, then start a trial."))
                            Action(l("仮更新","Start trial")){ask(b.getValue("file")){work{g.trial(candidate,::probe);refresh{pages=listOf(1,3)}}}}
                        }
                        13->Action(l("この版とそのセーブに切り替え","Switch to this version and its own saves")){
                            ask(b.getValue("file")){work{
                                candidate.verify();candidate.read()
                                g.change("active" to candidate.dir.name,"trial" to "")
                                refresh{pages=listOf(1,3)}
                            }}
                        }
                    }
                }
            }
            14->{
                var token by remember{mutableIntStateOf(0)}
                load(token,{(0..10).map{v.dir.resolve("slot$it").lastModified()}}){times->
                    times.forEachIndexed{i,time->
                        Text((if(i==0)"AUTO" else "Slot $i")+"   ·   "+if(time==0L)"—" else Date(time).toString())
                        if(time!=0L)load(i to time,{v.state(i)!!.second}){bytes->
                            Image(BitmapFactory.decodeByteArray(bytes,0,bytes.size).asImageBitmap(),null,Modifier.width(150.dp))
                        }
                        if(running){
                            Row{
                                if(i>0)TextButton({
                                    val action={work{engine.save(i);ui{token++}}}
                                    if(time!=0L)ask(l("上書きしますか？","Overwrite?"),action)else action()
                                }){Text(l("保存","Save"))}
                                if(time!=0L)TextButton({ask(l("読み込みますか？","Load?")){work{
                                    engine.battery();check(engine.core.restore(engine.handle,v.state(i)!!.first));ui{resumeGame()}
                                }}}){Text(l("ロード","Load"))}
                            }
                        }
                    }
                }
            }
            16->choices.forEach{(name,data)->
                val hash=remember(data){data.sha()}
                Action("$name · ${data.size} B\n$hash",validSize(data.size)){
                    ask(l("このデータを採用しますか？","Use this save?")){work{
                        v.save(data,prefs["format"]?:"sav",prefs["both"]!="0")
                        refresh{back()}
                    }}
                }
            }
            26,27,29,30,32->Tools(g)
            31->load(v.dir,{v.meta}){info->info.forEach{(k,x)->Text("$k   ·   $x")};Text("mGBA "+engine.core.version())}
            37->{
                Action(l("登録のみ解除","Unregister")){work{g.change("hidden" to "1");refresh(null){home()}}}
                Action(l("内部コピーも削除","Delete local files")){
                    ask(g.title+"\n"+g.dir.path+"\n"+l("全バージョン・セーブ・ステート・設定を完全削除します。外部原本は保持します。","Permanently delete all local versions, saves, states and settings. External originals stay intact.")){
                        work{check(g.dir.deleteRecursively());refresh(null){home()}}
                    }
                }
            }
        }
    }
    @Composable private fun Settings(){
        when(page){
            17,18->{
                Box(Modifier.fillMaxWidth().height(280.dp)){Controls(true)}
                if(page==17){
                    cycle("finish",l("質感","Finish"),l("光沢|マット|半透明風","Gloss|Matte|Translucent").split("|"))
                    val names=l("パールピンク|プラチナシルバー|ブラック|ブルー|レッド|パープル|ホワイト|ミントグリーン|ゴールド|クリアパープル","Pearl pink|Platinum|Black|Blue|Red|Purple|White|Mint|Gold|Clear purple").split("|")
                    shells.forEachIndexed{i,s->Action(names[i]+"   "+s){set("shell",s)}}
                    listOf("shell","button").forEach{k->field("$k #RRGGBB"){if(it.matches(Regex("#[a-fA-F0-9]{6}")))set(k,it)else message("#RRGGBB")}}
                }else{
                    var i by remember{mutableIntStateOf(0)}
                    Action("◀  "+labels[i]+"  ▶"){i=(i+1)%12}
                    range("size$i",l("サイズ","Size"),1f,.6f..1.5f)
                    range("alpha$i",l("透明度","Opacity"),1f,.1f..1f)
                    field("#RRGGBB"){if(it.matches(Regex("#[a-fA-F0-9]{6}")))set("color$i",it)}
                    Action(l("配置をリセット","Reset layout")){
                        val keys=prefs.keys.filter{it.matches(Regex("(x|y|size|alpha|color)\\d+"))}
                        val game=selected
                        work{
                            if(game==null)lib.settings.store(global-keys)
                            else game.dir.resolve("index").store(Game(game.dir).info-keys)
                            refresh()
                        }
                    }
                }
            }
            19->{
                cycle("pad",l("方向","Direction"),l("十字|独立|スティック","D-pad|Separate|Stick").split("|"))
                range("dead",l("デッドゾーン","Dead zone"),.2f,.05f.. .7f)
                flag("buzz",l("振動","Haptics"),true)
                range("power",l("強さ","Strength"),95f,1f..255f)
                range("ms","ms",12f,5f..50f)
                flag("stickBuzz",l("スティック方向変更時の振動","Vibrate on direction change"),true)
                flag("hold",l("長押し固定・再タップで解除","Hold to lock, tap to release"))
                flag("longBuzz",l("固定時の振動","Vibrate on lock"))
                flag("fire",l("連射 A/B","Rapid A/B"))
                cycle("rate","Frames",listOf("3","2","4","6"),listOf("3","2","4","6"))
                flag("hide",l("仮想ボタンを隠す","Hide touch controls"))
            }
            20->{
                flag("autoHide",l("接続時に画面ボタンを隠す","Hide touch controls on connect"))
                Text(inputName)
                inputs.inputDeviceIds.toList().mapNotNull{inputs.getInputDevice(it)}.filter{it.supportsSource(InputDevice.SOURCE_GAMEPAD)}.forEach{Text(it.name)}
                labels.forEachIndexed{i,k->Action(if(learn==i)l("キーを押す","Press key")else k){learn=i}}
            }
            21->{
                val values=listOf("2","1.5","2.5","3","4","8","16")
                cycle("speed","TURBO",values,values)
                field("× 1.01–16",prefs["speed"]?:"2"){if((it.toFloatOrNull()?:0f) in 1.01f..16f)set("speed",it)}
                links(23)
            }
            22->{
                cycle("filter",l("拡大","Scaling"),listOf("Nearest","Bilinear","Scale2x","Scale2x + Bilinear"))
                cycle("lcd","LCD",listOf("Off","Grid","Scanlines"))
                flag("fps","FPS")
            }
            23->{
                range("volume",l("音量","Volume"),.75f,0f..1f)
                cycle("fastAudio","TURBO",l("音程維持|倍速|ミュート","Preserve pitch|Speed|Mute").split("|"),listOf("2","1","0"))
                Text(l("16倍まで対応。高倍率では音程維持がおすすめです。","Up to 16×. Use Preserve pitch at high speeds."))
                if(selected!=null)Text(l("このゲームの設定が優先されます。","Game settings override the global setting."))
            }
            24->{
                flag("low",l("低遅延オーディオ","Low-latency audio"),true)
                flag("auto",l("倍速時自動スキップ","Auto skip in turbo"),true)
                cycle("skip",l("描画スキップ","Skip frames"),(0..5).map{it.toString()},(0..5).map{it.toString()})
            }
            43->{
                cycle("lang","Language",listOf("日本語","English"),listOf("ja","en"),true)
                cycle("theme",l("テーマ","Theme"),l("システム|ライト|ダーク","System|Light|Dark").split("|"),common=true)
            }
        }
    }
    private fun codes(g:Game,values:Options)=work{
        val updated=Game(g.dir).info+values
        val h=if(running)engine.handle else engine.core.open(g.current.rom.path,byteArrayOf())
        check(h!=0L)
        try{engine.core.applyCodes(h,updated)}
        catch(t:Exception){engine.core.applyCodes(h,g.info);throw t}
        finally{if(!running)engine.core.close(h)}
        g.dir.resolve("index").store(updated)
        refresh{if(page==27)back()}
    }
    @Composable private fun Tools(g:Game){
        var token by remember{mutableIntStateOf(0)}
        val h=engine.handle
        when(page){
            26->{
                links(27)
                g.info.filterKeys{it.startsWith("code.")}.forEach{(key,v)->
                    val on=g.info["on.$key"]=="1"
                    Text(v.drop(1))
                    Action((if(on)"● "else"○ ")+key.drop(5)){codes(g,mapOf("on.$key" to if(on)"0" else "1"))}
                }
            }
            27->{
                var name by remember{mutableStateOf("")}
                var lines by remember(g.info["draft"]){mutableStateOf(g.info["draft"].orEmpty())}
                cycle("kind",l("形式","Type"),listOf("CodeBreaker","GameShark","Action Replay"),listOf("1","2","3"))
                OutlinedTextField(name,{name=it},label={Text(l("グループ / 名前","Group / name"))})
                OutlinedTextField(lines,{lines=it},label={Text("XXXXXXXX XXXX…")})
                Action(l("ファイル","Import")){choose("code")}
                Action(l("有効にして保存","Save & enable"),name.isNotBlank()&&lines.isNotBlank()){
                    codes(g,mapOf("code.$name" to ((prefs["kind"]?:"1")+lines),"on.code.$name" to "1"))
                }
            }
            29->{
                var q by remember{mutableStateOf("")}
                Action("${width*8} bit"){width=width%4*2;search=Search();token++}
                Action(if(signed)"±" else "+"){signed=!signed;search=Search();token++}
                Action(if(radix==16)"HEX" else "DEC"){radix=26-radix}
                OutlinedTextField(q,{q=it},label={Text("Value")})
                l("不明|一致|増加|減少|変化|同じ","Unknown|Equal|Increased|Decreased|Changed|Unchanged").split("|").forEachIndexed{i,label->
                    Action(label,i!=1||q.toLongOrNull(radix)!=null){
                        work{
                            search.width=width;search.signed=signed
                            search.scan(engine.core.ram(h),i,q.toLongOrNull(radix)?:0)
                            ui{token++}
                        }
                    }
                }
                Action("Reset"){search=Search();token++}
                key(token){
                    Text("${search.offsets.size} · first 100")
                    search.offsets.take(100).forEach{i->Action("%08X   ".format(0x2000000+i)+search.value(search.previous!!,i).toString(radix)){address=i;go(30)}}
                }
            }
            30->{
                field("02000000–0203FFFF") {s->s.toIntOrNull(16)?.let{if(it in 0x2000000..0x203ffff)address=it-0x2000000}}
                Action("${width*8} bit"){width=width%4*2}
                load(address to token,{engine.core.ram(h)}){ram->
                    Text("%08X\n".format(address+0x2000000)+ram.copyOfRange(address,minOf(address+64,ram.size)).joinToString(" "){"%02X".format(it)})
                }
                field("HEX"){value->value.toLongOrNull(16)?.let{n->if(address+width<=262144)work{engine.core.write(h,address,n.toInt(),width);ui{token++}}}}
                Action(l("現在値を固定","Freeze")){work{
                    val bytes=engine.core.ram(h);require(address+width<=bytes.size)
                    engine.frozen[address]=Search().apply{width=this@MainActivity.width}.value(bytes,address).toInt() to width
                }}
                Action(l("固定解除","Unfreeze")){work{engine.frozen.remove(address)}}
                Action("★"){set("bookmark","$address")}
                g.info["bookmark"]?.let{Action("★ %08X".format(0x2000000+it.toInt())){address=it.toInt()}}
            }
            32->{
                key(token){Text("Frame ${engine.frames}");load(token,{engine.png()}){Image(BitmapFactory.decodeByteArray(it,0,it.size).asImageBitmap(),null,Modifier.fillMaxWidth())}}
                Action("+1"){work{engine.step();ui{token++}}}
                Action(l("再開","Resume")){resumeGame()}
            }
        }
    }
    private var drive by mutableStateOf<Drive?>(null)
    private var remote by mutableStateOf(listOf<CloudFile>())
    private val client by lazy{com.google.android.gms.auth.api.identity.Identity.getAuthorizationClient(this)}
    private val consent=registerForActivityResult(StartIntentSenderForResult()){result->
        if(result.resultCode==RESULT_OK)runCatching{connected(client.getAuthorizationResultFromIntent(result.data).accessToken)}.onFailure{message(it.toString())}
    }
    private fun connected(token:String?){
        if(token==null)return
        val d=Drive(token);drive=d;reload(d)
    }
    private fun reload(d:Drive)=work{
        val files=try{d.list()}catch(e:IOException){Thread.sleep(600);d.list()}
        ui{remote=files}
    }
    private fun authorize(){
        val scope=com.google.android.gms.common.api.Scope("https://www.googleapis.com/auth/drive.appdata")
        val request=com.google.android.gms.auth.api.identity.AuthorizationRequest.builder().setRequestedScopes(listOf(scope)).build()
        client.authorize(request).addOnSuccessListener{result->
            if(result.hasResolution())consent.launch(androidx.activity.result.IntentSenderRequest.Builder(result.pendingIntent!!).build())
            else connected(result.accessToken)
        }.addOnFailureListener{message(it.toString())}
    }
    private fun share(file:File){
        val uri=androidx.core.content.FileProvider.getUriForFile(this,"$packageName.files",file)
        val intent=Intent(Intent.ACTION_SEND).setType(if(file.extension=="png")"image/png" else "video/mp4")
            .putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(intent,file.name))
    }
    @Composable private fun Capture(){
        if(running){
            load(Unit,{engine.png()}){Image(BitmapFactory.decodeByteArray(it,0,it.size).asImageBitmap(),null,Modifier.fillMaxWidth().aspectRatio(1.5f))}
            Action("PNG"){send("png","NOA-${stamp()}.png")}
            Action(l("画像を共有","Share image")){work{
                val file=captures.resolve("NOA-${stamp()}.png");file.publish(engine.png());ui{share(file)}
            }}
            if(!recording){
                flag("mic",l("ゲーム音声を録音","Record game audio"),true)
                Action("● MP4"){work{
                    captures.mkdirs()
                    val file=captures.resolve("NOA-${stamp()}.mp4")
                    recordingFile=file
                    engine.recorder=Recorder(file,prefs["mic"]!="0",engine.error)
                    ui{recording=true;resumeGame()}
                }}
            }else Action("■ MP4"){work{try{engine.stopRecording()}finally{ui{recording=false}}}}
        }
        if(!recording)load(busy,{captures.listFiles().orEmpty().sortedByDescending{it.name}}){files->
            files.forEach{file->
                Text(file.name)
                Row{
                    TextButton({share(file)}){Text(l("共有","Share"))}
                    TextButton({recordingFile=file;send("movie",file.name)}){Text(l("書き出す","Export"))}
                    TextButton({ask(file.name){work{check(file.delete())}}}){Text(l("削除","Delete"))}
                }
            }
        }
    }
    @Composable private fun Cloud(){
        val d=drive
        if(d==null){
            Text(l("Google Play 開発者サービスと登録済みの署名が必要です。","Requires Play services and an OAuth-registered signing certificate."))
            Action("Google Drive"){authorize()}
            return
        }
        Action(l("再取得","Refresh")){reload(d)}
        Action(l("全体バックアップ","Full backup")){work{
            val zip=File.createTempFile("noa",".zip",cacheDir)
            lib.pack(zip.outputStream())
            ui{ask(l("ROM・セーブ・設定・履歴をDriveに送信しますか？","Upload ROMs, saves, settings and history to Drive?")+" ${zip.length()} B"){
                work{try{d.upload(zip,"NOA-${stamp()}.zip");val list=d.list();ui{remote=list}}finally{zip.delete()}}
            }}
        }}
        games.filter{it.info["hidden"]!="1"}.forEach{g->
            Action("↑ "+g.title+" · .sav"){work{
                val data=g.current.read();require(data.isNotEmpty())
                val name=g.current.meta.getValue("sha")+"-"+data.sha()+".sav"
                if(remote.none{it.name==name}){
                    val file=File.createTempFile("save",".sav",cacheDir)
                    try{file.writeBytes(data);d.upload(file,name)}finally{file.delete()}
                }
                val list=d.list();ui{remote=list}
            }}
        }
        remote.forEach{item->
            if(item.name.endsWith(".zip"))Action("↓ ${item.name} · ${item.bytes} B"){
                work{val dest=d.get(item,lib::stage);ui{pending=dest;go(35)}}
            }
            if(item.name.endsWith(".sav"))Action("↓ "+item.name.take(12)+" · "+item.name.takeLast(14)){
                work{
                    val g=games.first{it.current.meta["sha"]==item.name.substringBefore("-")}
                    val data=d.get(item){it.readNBytes(131073)}
                    check(validSize(data.size)&&item.name.endsWith("-"+data.sha()+".sav"))
                    ui{selected=g;pages=listOf(1,3)}
                    resolve(g,listOf(("Drive · "+g.title) to data))
                }
            }
        }
        Action(l("連携解除","Revoke access")){work{d.revoke();ui{drive=null;remote=emptyList()}}}
    }
}
