package it.milanpartite.next

import android.Manifest
import android.animation.ValueAnimator
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.provider.CalendarContract
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.*
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val Red=MilanBrandRed
private val RedText=MilanReadableRed
private val Bg=MilanDarkBackground
private val Panel=MilanPanel
private val Line=Color(0xFF292C34)
private val Muted=Color(0xFF9CA3B1)
private val Green=Color(0xFF6DDEA3)
private val Gold=Color(0xFFF0B56D)
private val White=Color(0xFFF4F4F6)
private val CardShape=RoundedCornerShape(18.dp)
fun formatDate(time:Long)=if(time<=0)"Data da definire" else Instant.ofEpochMilli(time).atZone(ZoneId.of("Europe/Rome")).format(DateTimeFormatter.ofPattern("EEE d MMM · HH:mm",Locale.ITALIAN))
private fun localStatus(m:Match)=when{m.live->m.minute?.let{"$it' · "+if(m.status=="HT")"Intervallo" else "Live"}?:"Diretta";m.finished->"Finale";m.scheduled->formatDate(m.kickoff);m.status=="PST"->"Rinviata";m.status=="CANC"->"Annullata";else->m.status}

class MainActivity:ComponentActivity(){
    // Every pause invalidates a prior install click, even when the same Activity resumes
    // before the asynchronous integrity check completes. Rotation invalidates the old instance.
    internal var updateForegroundEpoch=0L
        private set
    private val updateInstaller=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){UpdateSession.installerReturned()}
    internal fun launchUpdateInstaller(intent:Intent){updateInstaller.launch(intent)}
    override fun onResume(){super.onResume();updateForegroundEpoch++}
    override fun onPause(){updateForegroundEpoch++;super.onPause()}
    var launchTarget by mutableStateOf<String?>(null)
        private set
    fun consumeTarget(){launchTarget=null}
    override fun onNewIntent(intent:Intent){
        super.onNewIntent(intent);setIntent(intent);launchTarget=intent.getStringExtra("milan_target")
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState);enableEdgeToEdge()
        launchTarget=intent.getStringExtra("milan_target")
        Notifications.channels(this);SyncWorker.schedule(this);UpdateWorker.schedule(this);MatchDayWorker.schedule(this)
        setContent{
            MaterialTheme(colorScheme=darkColorScheme(primary=RedText,onPrimary=Bg,background=Bg,surface=Panel,onSurface=White,onSurfaceVariant=Muted,secondary=Color(0xFFF2A5AE),outline=Line,surfaceVariant=Panel,primaryContainer=Color(0xFF41202A),onPrimaryContainer=White)){
                MilanApp(this)
            }
        }
    }
}

@Composable
private fun MilanApp(activity:MainActivity){
    val store=remember{Store(activity)}
    // Each foreground session has its own baseline; never animate a cached score on resume.
    var visibleSince by remember(activity){mutableLongStateOf(if(activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))System.currentTimeMillis() else 0L)}
    DisposableEffect(activity){
        val observer=LifecycleEventObserver{_,event->
            if(event==Lifecycle.Event.ON_RESUME)visibleSince=System.currentTimeMillis()
            if(event==Lifecycle.Event.ON_PAUSE)visibleSince=0L
        }
        activity.lifecycle.addObserver(observer)
        onDispose{activity.lifecycle.removeObserver(observer)}
    }
    var pendingUpdate by remember{mutableStateOf(UpdateMonitor.cached(activity))}
    var updateChecking by remember{mutableStateOf(false)}
    var updateError by remember{mutableStateOf<String?>(null)}
    var lastUpdateCheck by remember{mutableLongStateOf(UpdateMonitor.lastSuccess(activity))}
    var dialogIdentity by rememberSaveable{mutableStateOf<String?>(null)}
    var displayedUpdate by remember{mutableStateOf<AppUpdate?>(null)}
    var shownInForeground by rememberSaveable{mutableLongStateOf(0L)}
    val updateJob by UpdateSession.state.collectAsState()
    var snap by remember{mutableStateOf(store.snapshot)}
    var tab by remember{mutableStateOf("Home")}
    var selected by remember{mutableStateOf<Match?>(null)}
    var noSpoiler by remember{mutableStateOf(store.noSpoiler)}
    var revealed by remember{mutableStateOf(false)}
    var busy by remember{mutableStateOf(false)}
    var message by remember{mutableStateOf("")}
    val scope=rememberCoroutineScope()
    val snackbar=remember{SnackbarHostState()}
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){}
    fun refresh(force:Boolean=false,silent:Boolean=false){
        if(busy)return
        scope.launch{
            busy=true
            try{snap=Repository.refresh(activity,force=force);if(!silent&&snap.note.isNotBlank())message=snap.note}
            finally{busy=false}
        }
    }
    fun openUpdate(u:AppUpdate){
        displayedUpdate=u;dialogIdentity=u.identity;shownInForeground=u.code
    }
    fun checkAppUpdate(force:Boolean=true){
        if(updateChecking)return
        scope.launch{
            updateChecking=true;updateError=null
            try{
                pendingUpdate=UpdateMonitor.check(activity,force=force);lastUpdateCheck=UpdateMonitor.lastSuccess(activity)
                if(force){
                    val found=pendingUpdate
                    if(found!=null&&activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))openUpdate(found)
                    else if(found==null){displayedUpdate=null;dialogIdentity=null}
                }
            }catch(e:Exception){
                if(e is CancellationException)throw e
                pendingUpdate=null
                updateError="Controllo aggiornamenti non riuscito. Riprova."
                if(force)message=updateError.orEmpty()
            }finally{updateChecking=false}
        }
    }
    fun spoiler(v:Boolean){
        noSpoiler=v;store.noSpoiler=v;revealed=false
        MatchWidget.refresh(activity)
        // Store clears old spoiler notifications and Telegram queue for every entry point.
    }
    fun monitor(){
        if(Build.VERSION.SDK_INT>=33&&!Notifications.allowed(activity)){
            permission.launch(Manifest.permission.POST_NOTIFICATIONS);message="Concedi le notifiche, poi avvia il monitoraggio.";return
        }
        runCatching{ContextCompat.startForegroundService(activity,Intent(activity,MatchPollService::class.java))}
            .onSuccess{message="Monitoraggio richiesto. Attivo durante la finestra della partita."}.onFailure{message="Impossibile avviare il monitoraggio."}
    }
    fun calendar(m:Match){
        val i=Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE,"${m.home} – ${m.away}")
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME,m.kickoff)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME,m.kickoff+2*3600000)
            .putExtra(CalendarContract.Events.EVENT_LOCATION,m.venue)
            .putExtra(CalendarContract.Events.DESCRIPTION,m.competition+if(m.tv.isBlank())"" else " · TV: ${m.tv}")
        runCatching{activity.startActivity(i)}.onFailure{message="Nessuna app calendario disponibile"}
    }
    BackHandler(selected!=null){selected=null;revealed=false}
    LaunchedEffect(Unit){
        refresh()
        checkAppUpdate(false)
        while(isActive){delay(3000)
            if(!updateChecking){
                pendingUpdate=UpdateMonitor.cached(activity)
                val checked=UpdateMonitor.lastSuccess(activity)
                if(UpdateMonitor.fresh(activity)&&checked>=lastUpdateCheck)updateError=null
                lastUpdateCheck=checked
            }
            if(!busy){val cached=store.snapshot;if(cached.updated>=snap.updated)snap=cached}
        }
    }
    LaunchedEffect(activity.launchTarget){
        val target=activity.launchTarget?:return@LaunchedEffect
        if(target=="updates"){
            selected=null;tab="Altro";revealed=false
            val found=UpdateMonitor.cached(activity)
            if(found!=null)openUpdate(found)else checkAppUpdate(true)
        }
        else if(target.startsWith("match:")){
            tab="Home";revealed=false
            selected=store.snapshot.matches.firstOrNull{it.id==target.removePrefix("match:")}
        }
        activity.consumeTarget()
    }
    LaunchedEffect(message){if(message.isNotBlank()){snackbar.showSnackbar(message);message=""}}
    val scroll=remember(tab,selected?.id){ScrollState(0)}
    LaunchedEffect(visibleSince){if(visibleSince==0L)shownInForeground=0L}
    // Auto-open only while safely at the idle Home screen, never during a live match,
    // navigation, scroll, background work or an in-progress update.
    val safeUpdateHome=tab=="Home"&&selected==null&&safeFixtureUpdatePrompt(snap,System.currentTimeMillis(),visibleSince)&&!busy&&!updateChecking&&scroll.value==0&&!scroll.isScrollInProgress&&dialogIdentity==null&&!updateJob.transfer.busy
    LaunchedEffect(visibleSince,pendingUpdate,safeUpdateHome){
        val u=pendingUpdate?:return@LaunchedEffect
        val confirmedOffer=UpdateMonitor.allowsAutomatic(activity,u)
        if(activity.launchTarget==null&&autoOfferUpdate(confirmedOffer,visibleSince>0L,safeUpdateHome,confirmedOffer,shownInForeground==u.code))openUpdate(u)
    }
    val dialogUpdate=displayedUpdate?.takeIf{it.identity==dialogIdentity}
        ?:updateJob.update?.takeIf{it.identity==dialogIdentity}
        ?:pendingUpdate?.takeIf{it.identity==dialogIdentity}
    LaunchedEffect(dialogIdentity,dialogUpdate,updateChecking){
        if(dialogIdentity!=null&&dialogUpdate==null&&!updateChecking)dialogIdentity=null
    }
    dialogUpdate?.let{u->
        val transfer=if(updateJob.update?.identity==u.identity)updateJob.transfer else UpdateTransfer()
        MilanUpdateDialog(u,transfer,UpdateMonitor.confirmed(activity,u)&&!updateChecking,
            updateJob.transfer.busy&&updateJob.update?.identity!=u.identity,updateChecking,updateError,
            onDownload={UpdateSession.download(activity,u)},onInstall={UpdateSession.requestInstall(activity,u){message=it}},
            onCancel={UpdateSession.cancelOrDiscard(u)},onRecheck={checkAppUpdate(true)},
            onSkip={
                val state=UpdateSession.state.value
                if(state.update?.identity!=u.identity||state.transfer.stage !in setOf(UpdateTransferStage.INSTALLING,UpdateTransferStage.HANDOFF)){
                    UpdateMonitor.skip(activity,u);UpdateSession.cancelOrDiscard(u);displayedUpdate=null;dialogIdentity=null
                }
            },
            onLater={
                val state=UpdateSession.state.value
                if(state.update?.identity!=u.identity||state.transfer.stage !in setOf(UpdateTransferStage.INSTALLING,UpdateTransferStage.HANDOFF)){
                    UpdateMonitor.later(activity,u);displayedUpdate=null;dialogIdentity=null
                }
            })
    }
    Scaffold(containerColor=Bg,snackbarHost={SnackbarHost(snackbar)},topBar={
        Column(Modifier.fillMaxWidth().background(Bg).statusBarsPadding()){
            Row(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically){
                if(selected!=null)IconButton(onClick={selected=null;revealed=false}){Icon(Icons.Default.ArrowBack,"Indietro",tint=White)}
                else Image(painterResource(R.drawable.ic_diavolo_app),contentDescription=null,modifier=Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)){
                    Text(if(selected==null)"Milan Partite" else "Centro partita",modifier=Modifier.semantics{heading()},fontSize=21.sp,fontWeight=FontWeight.Black,color=White)
                    if(selected==null)Text("v${BuildConfig.VERSION_NAME}",color=Muted,fontSize=10.sp)
                }
                if(selected==null)IconButton(onClick={refresh(true)},enabled=!busy,modifier=Modifier.semantics{contentDescription=if(busy)"Aggiornamento dati in corso" else "Aggiorna dati"}){
                    if(busy)CircularProgressIndicator(Modifier.size(22.dp),color=Red,strokeWidth=2.dp)
                    else Icon(Icons.Default.Refresh,null,tint=RedText)
                }
            }
            HorizontalDivider(color=Line)
        }
    },bottomBar={
        if(selected==null){
            Column(Modifier.background(Panel)){
                HorizontalDivider(color=Line)
                NavigationBar(containerColor=Panel,tonalElevation=0.dp,modifier=Modifier.heightIn(min=66.dp)){
                    listOf("Home" to Icons.Default.Home,"Partite" to Icons.Default.DateRange,"Classifica" to Icons.Default.List,"Avvisi" to Icons.Default.Notifications,"Altro" to Icons.Default.Settings).forEach{(label,icon)->
                        NavigationBarItem(selected=tab==label,onClick={tab=label;revealed=false},icon={Icon(icon,null,modifier=Modifier.size(23.dp))},label={Text(label,fontSize=10.sp,fontWeight=if(tab==label)FontWeight.Bold else FontWeight.Medium)},colors=NavigationBarItemDefaults.colors(selectedIconColor=RedText,selectedTextColor=White,unselectedIconColor=Muted,unselectedTextColor=Muted,indicatorColor=Red.copy(alpha=.14f)))
                    }
                }
            }
        }
    }){pad->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(scroll).padding(horizontal=16.dp).padding(top=14.dp,bottom=18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
            val chosen=selected?.let{original->snap.matches.firstOrNull{equivalent(it,original)}?:original}
            if(chosen!=null){
                DetailView(activity,chosen,noSpoiler&&!revealed,snap,if(noSpoiler)0L else visibleSince,onReveal={revealed=true},onCalendar={calendar(chosen)},onRefreshMatch={force->refresh(force,silent=!force)})
            }else when(tab){
                "Home"->{
                    pendingUpdate?.takeIf{UpdateMonitor.allowsAutomatic(activity,it)}?.let{u->
                        Surface(onClick={openUpdate(u)},shape=RoundedCornerShape(12.dp),color=Green.copy(alpha=.10f),border=BorderStroke(1.dp,Green.copy(alpha=.4f)),modifier=Modifier.fillMaxWidth()){
                            Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically){Icon(Icons.Default.Refresh,null,tint=Green,modifier=Modifier.size(20.dp));Spacer(Modifier.width(10.dp));Text("Nuova versione ${u.displayVersion} disponibile",color=White,fontWeight=FontWeight.SemiBold,fontSize=13.sp,modifier=Modifier.weight(1f));Icon(Icons.Default.KeyboardArrowRight,null,tint=Green)}
                        }
                    }
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        Column(Modifier.weight(1f)){
                            Text(when{snap.active!=null->"In diretta";snap.next!=null->"Prossima partita";snap.recent!=null->"Ultima partita";else->"Match center"},fontSize=21.sp,fontWeight=FontWeight.Black,color=White)
                        }
                        Surface(modifier=Modifier.heightIn(min=48.dp).clip(RoundedCornerShape(12.dp)).toggleable(value=noSpoiler,role=Role.Switch,onValueChange={spoiler(it)}),shape=RoundedCornerShape(12.dp),color=if(noSpoiler)Red.copy(alpha=.15f) else Panel,border=BorderStroke(1.dp,if(noSpoiler)Red else Line)){
                            Row(Modifier.padding(horizontal=10.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                Icon(Icons.Default.Lock,null,tint=if(noSpoiler)RedText else Muted,modifier=Modifier.size(16.dp))
                                Text(if(noSpoiler)"No spoiler ON" else "No spoiler",color=if(noSpoiler)White else Muted,fontSize=11.sp,fontWeight=FontWeight.SemiBold)
                            }
                        }
                    }
                    if(noSpoiler)Row(verticalAlignment=Alignment.CenterVertically){Text("Risultati e classifica nascosti",color=Muted,fontSize=12.sp,modifier=Modifier.weight(1f));TextButton(onClick={revealed=!revealed}){Text(if(revealed)"Nascondi" else "Mostra risultati")}}
                    val main=snap.active?:snap.next?:snap.recent
                    if(main!=null){
                        MatchCard(main,noSpoiler&&!revealed,onOpen={selected=main;revealed=false},hero=true,interactive=false,snapshot=snap,visibleSince=if(noSpoiler)0L else visibleSince)
                        MatchDayActions(
                            onOpen={selected=main;revealed=false},
                            onAlerts={tab="Avvisi";revealed=false}
                        )
                        if(main.scheduled&&main.kickoff>0)OutlinedButton(onClick={calendar(main)},modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(12.dp),border=BorderStroke(1.dp,Line)){Icon(Icons.Default.DateRange,null,modifier=Modifier.size(18.dp));Spacer(Modifier.width(8.dp));Text("Aggiungi al calendario",color=White)}
                    } else Section("Prima configurazione"){Text("LiveScore MCP carica il calendario senza chiave. Configura API-Football solo per migliorare la diretta.",color=Muted);Button(onClick={tab="Altro"}){Text("Configura fonti")}}
                    val canMonitor=snap.active!=null||(snap.next?.kickoff?:Long.MAX_VALUE)<=System.currentTimeMillis()+30*60000
                    if(canMonitor)Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        Button(onClick={monitor()},modifier=Modifier.weight(1f)){Text("Segui live")}
                        OutlinedButton(onClick={activity.stopService(Intent(activity,MatchPollService::class.java));message="Monitoraggio terminato"},modifier=Modifier.weight(1f)){Text("Ferma")}
                    }
                    if(!noSpoiler||revealed){
                        if(main?.scheduled==true)MatchDayPreview(activity,main,snap)
                        else RecentForm(snap.matches)
                    }
                    snap.next?.takeIf{it!=main}?.let{Heading("Prossima partita");MatchCard(it,noSpoiler&&!revealed,{selected=it;revealed=false});OutlinedButton(onClick={calendar(it)},modifier=Modifier.fillMaxWidth()){Text("Aggiungi al calendario")}}
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Heading("Ultimi risultati",Modifier.weight(1f))
                        TextButton(onClick={tab="Partite"}){Text("Vedi tutte");Icon(Icons.Default.KeyboardArrowRight,null,modifier=Modifier.size(18.dp))}
                    }
                    snap.matches.filter{it.finished}.sortedByDescending{it.kickoff}.take(4).forEach{m->MatchCard(m,noSpoiler&&!revealed,{selected=m;revealed=false})}
                    DataStatus(snap,store.remaining)
                }
                "Partite"->{
                    Heading("Calendario")
                    var filter by remember{mutableStateOf("Tutte")}
                    var competition by remember{mutableStateOf("")}
                    val competitions=snap.matches.map{it.competition}.filter{it.isNotBlank()}.distinct().sorted()
                    if(competition.isNotEmpty()&&competition !in competitions)LaunchedEffect(competition,competitions){competition=""}
                    Row(Modifier.fillMaxWidth().selectableGroup().background(Panel,RoundedCornerShape(14.dp)).padding(4.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                        listOf("Tutte","Prossime","Giocate").forEach{f->
                            Surface(modifier=Modifier.weight(1f).heightIn(min=48.dp).clip(RoundedCornerShape(10.dp)).selectable(selected=filter==f,role=Role.Tab,onClick={filter=f}),shape=RoundedCornerShape(10.dp),color=if(filter==f)Red.copy(alpha=.16f) else Color.Transparent){
                                Text(f,Modifier.padding(vertical=11.dp),textAlign=TextAlign.Center,color=if(filter==f)White else Muted,fontWeight=if(filter==f)FontWeight.Bold else FontWeight.Medium,fontSize=13.sp)
                            }
                        }
                    }
                    if(noSpoiler)TextButton(onClick={revealed=!revealed}){Text(if(revealed)"Nascondi" else "Mostra risultati")}
                    if(competitions.size>1)Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(7.dp)){
                        FilterChip(selected=competition.isEmpty(),onClick={competition=""},label={Text("Tutti i tornei")})
                        competitions.forEach{league->FilterChip(selected=competition==league,onClick={competition=league},label={Text(league)})}
                    }
                    val matches=snap.matches.filter{competition.isEmpty()||it.competition==competition}
                    val rows=when(filter){"Prossime"->matches.filter{it.scheduled||it.live}.sortedBy{it.kickoff};"Giocate"->matches.filter{it.finished}.sortedByDescending{it.kickoff};else->matches.filter{it.scheduled||it.live}.sortedBy{it.kickoff}+matches.filterNot{it.scheduled||it.live}.sortedByDescending{it.kickoff}}
                    if(rows.isEmpty())Text("Nessuna partita disponibile.",color=Muted)
                    if(filter=="Tutte"){
                        val upcoming=rows.filter{it.scheduled||it.live};val played=rows.filterNot{it.scheduled||it.live}
                        if(upcoming.isNotEmpty()){Heading("In programma");upcoming.forEach{m->MatchCard(m,noSpoiler&&!revealed,{selected=m;revealed=false})}}
                        if(played.isNotEmpty()){Heading("Archivio");played.forEach{m->MatchCard(m,noSpoiler&&!revealed,{selected=m;revealed=false})}}
                    }else rows.forEach{m->MatchCard(m,noSpoiler&&!revealed,{selected=m;revealed=false})}
                }
                "Classifica"->{
                    Heading("Classifica")
                    if(noSpoiler&&!revealed){Section("Classifica nascosta"){Text("La classifica può anticipare l'esito della partita.");Button(onClick={revealed=true}){Text("Mostra classifica")}}}
                    else TableView(activity)
                }
                "Avvisi"->{
                    Heading("Avvisi e promemoria")
                    Section("Notifiche"){
                        Toggle("No Spoiler",noSpoiler,onChange={spoiler(it)})
                        var goals by remember{mutableStateOf(store.goalEnabled)}
                        Toggle("Gol e fine partita",goals){goals=it;store.goalEnabled=it}
                        Button(onClick={if(Build.VERSION.SDK_INT>=33)permission.launch(Manifest.permission.POST_NOTIFICATIONS) else message="Notifiche disponibili"}){Text("Permessi notifiche")}
                        var compact by remember{mutableStateOf(store.compactWatchAlerts)}
                        Toggle("Avvisi compatti per smartwatch",compact){compact=it;store.compactWatchAlerts=it}
                        Text("Lo smartwatch può riprodurre le notifiche del telefono. Risultati nascosti con No spoiler; la visibilità a schermo bloccato dipende anche dalle impostazioni Android e dell'orologio.",color=Muted,fontSize=13.sp)
                        var lockScore by remember{mutableStateOf(store.lockScreenScore)}
                        Toggle("Mostra punteggio a schermo bloccato",lockScore){lockScore=it;store.lockScreenScore=it
                            if(!it)message="Diretta rimossa: riavvia Segui live per continuare privatamente."}
                        Text("Consenso separato: abilita anche il punteggio nella pillola. Senza consenso la pillola mostra solo LIVE. No Spoiler ha sempre la precedenza.",color=Muted,fontSize=13.sp)
                        var popup by remember{mutableStateOf(store.floatingGoals)}
                        Toggle("Avviso flottante per i gol",popup){popup=it;store.floatingGoals=it}
                        Text("Se disattivato, i gol usano il canale normale. La visualizzazione dipende dalle impostazioni Android.",color=Muted,fontSize=13.sp)
                        if(popup)OutlinedButton(onClick={
                            runCatching{activity.startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,activity.packageName).putExtra(Settings.EXTRA_CHANNEL_ID,"goal_popup"))}.onFailure{message="Impostazioni canale non disponibili"}
                        }){Text("Impostazioni avviso gol")}
                        Text(if(Build.VERSION.SDK_INT<36)"Diretta standard: la pillola richiede Android 16." else if(Notifications.canPromote(activity))"Live Updates consentiti: Android può mostrare la pillola durante Segui live." else "Live Updates non consentiti: rimane disponibile la notifica standard.",color=Muted,fontSize=13.sp)
                        if(Build.VERSION.SDK_INT>=36)OutlinedButton(onClick={
                            runCatching{activity.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,activity.packageName))}
                                .recoverCatching{activity.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,activity.packageName))}
                                .onFailure{message="Impostazioni notifiche non disponibili"}
                        }){Text("Impostazioni Live Updates")}
                    }
                    Section("Match Day"){
                        var active by remember{mutableStateOf(store.matchDayEnabled)}
                        var lineup by remember{mutableStateOf(store.matchDayLineup)}
                        var kickoff by remember{mutableStateOf(store.matchDayKickoff)}
                        Toggle("Match Day automatico",active){active=it;store.matchDayEnabled=it
                            if(it)MatchDayWorker.schedule(activity,snap) else MatchDayWorker.stop(activity)}
                        if(active){
                            Toggle("Formazione disponibile",lineup){lineup=it;store.matchDayLineup=it}
                            Toggle("Calcio d'inizio confermato",kickoff){kickoff=it;store.matchDayKickoff=it}
                            Text("Prima della partita cerca la formazione, se fornita dalla fonte. Durante la partita aggiorna gol e finale secondo i tuoi avvisi. Con No spoiler gli avvisi di diretta restano nascosti.",color=Muted,fontSize=13.sp)
                            Text("Android può ritardare gli aggiornamenti in background. Per seguire la diretta più frequentemente, usa Segui live.",color=Muted,fontSize=12.sp)
                        }else Text("Restano disponibili il monitoraggio manuale e i normali promemoria.",color=Muted,fontSize=13.sp)
                    }
                    Section("Monitoraggio live"){
                        Text("Il monitoraggio è disponibile da 30 minuti prima della partita.",color=Muted,fontSize=13.sp)
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            Button(onClick={monitor()},modifier=Modifier.weight(1f),enabled=snap.active!=null||(snap.next?.kickoff?:Long.MAX_VALUE)<=System.currentTimeMillis()+30*60000){Text("Segui live")}
                            OutlinedButton(onClick={activity.stopService(Intent(activity,MatchPollService::class.java));message="Monitoraggio terminato"},modifier=Modifier.weight(1f)){Text("Ferma")}
                        }
                    }
                    Section("Promemoria"){
                        var enabled by remember{mutableStateOf(store.reminderEnabled)}
                        var mins by remember{mutableIntStateOf(store.reminder)}
                        Toggle("Ricorda il calcio d'inizio",enabled){enabled=it;store.reminderEnabled=it;Reminder.schedule(activity,snap.next)}
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(5.dp)){listOf(15,30,60,120).forEach{v->FilterChip(selected=mins==v,onClick={mins=v;store.reminder=v;Reminder.schedule(activity,snap.next)},label={Text(if(v<60)"${v}m" else "${v/60}h")})}}
                        if(Build.VERSION.SDK_INT>=31&&!activity.getSystemService(android.app.AlarmManager::class.java).canScheduleExactAlarms())OutlinedButton(onClick={runCatching{activity.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:${activity.packageName}")))}.onFailure{message="Impostazione non disponibile"}}){Text("Abilita promemoria precisi")}
                    }
                    TelegramSettings(store){message=it}
                }
                else->{Heading("Impostazioni");SettingsView(activity,store,pendingUpdate,updateJob,updateChecking,lastUpdateCheck,updateError,onCheckUpdate={checkAppUpdate(true)},onOpenUpdate={openUpdate(it)},onSaved={refresh(true)},onRestored={noSpoiler=store.noSpoiler;revealed=false;MatchWidget.refresh(activity);Reminder.schedule(activity,snap.next)},notify={message=it})}
            }
        }
    }
}

@Composable private fun Heading(title:String,modifier:Modifier=Modifier){
    Text(title,modifier=modifier.semantics{heading()},fontSize=20.sp,fontWeight=FontWeight.Bold,color=White)
}
@Composable private fun Section(title:String,content:@Composable ColumnScope.()->Unit){
    Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=CardShape,border=BorderStroke(1.dp,Line),modifier=Modifier.fillMaxWidth()){
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){Text(title,modifier=Modifier.semantics{heading()},fontSize=17.sp,fontWeight=FontWeight.Bold);content()}
    }
}
@Composable private fun TeamBadge(team:String,size:Int=42,providerId:Int=0){
    val context=LocalContext.current.applicationContext
    val id=providerId.takeIf{it>0}?:TeamCrests.idFor(team)
    val crest by produceState<android.graphics.Bitmap?>(initialValue=null,key1=id){
        value=null
        if(id!=null)value=TeamCrests.load(context,id)
    }
    val milan=team.equals("AC Milan",true)||team.equals("Milan",true)
    val hue=when{
        team.contains("Napoli",true)||team.contains("Como",true)->Color(0xFF4089CE)
        team.contains("Inter",true)->Color(0xFF3862D4)
        team.contains("Roma",true)->Color(0xFFD37735)
        team.contains("Fiorentina",true)->Color(0xFF8A65C7)
        team.contains("Juventus",true)->Color(0xFFC9CBD1)
        else->Color(0xFF8994A6)
    }
    val words=team.split(" ").filter{it.length>2&&!it.all{c->c.isDigit()}}
    val letters=if(words.isEmpty())team.take(2).uppercase() else if(words.size==1)words.first().take(3).uppercase() else words.take(2).joinToString(""){it.take(1)}.uppercase()
    Box(Modifier.size(size.dp).clearAndSetSemantics{}.clip(RoundedCornerShape((size/4).dp)).background(if(milan)Color(0xFF202027) else hue.copy(alpha=.12f)).border(1.dp,if(milan)Red.copy(alpha=.7f) else hue.copy(alpha=.25f),RoundedCornerShape((size/4).dp)),contentAlignment=Alignment.Center){
        if(crest!=null)Image(crest!!.asImageBitmap(),contentDescription=null,modifier=Modifier.fillMaxSize(.79f),contentScale=ContentScale.Fit)
        else if(milan)Image(painterResource(R.drawable.ic_diavolo_app),null,modifier=Modifier.fillMaxSize(.88f))
        else Text(letters,fontWeight=FontWeight.Black,color=White,fontSize=(size*.34).sp)
    }
}
private fun resultForMilan(m:Match):String?{
    if(!m.finished||m.status=="PEN")return null
    val home=m.homeGoals?:return null;val away=m.awayGoals?:return null
    val diff=when{sameTeam(m.home,"AC Milan")->home-away;sameTeam(m.away,"AC Milan")->away-home;else->return null}
    return when{diff>0->"V";diff<0->"P";else->"N"}
}
private fun resultColor(result:String)=when(result){"V"->Green;"P"->Red;else->Gold}
@Composable private fun RecentForm(matches:List<Match>){
    val form=matches.filter{it.finished}.sortedByDescending{it.kickoff}.take(5).mapNotNull{resultForMilan(it)}.asReversed()
    if(form.isEmpty())return
    Column(Modifier.fillMaxWidth().background(Panel,CardShape).border(1.dp,Line,CardShape).padding(14.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
        Row(verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                Text("Forma recente",fontWeight=FontWeight.Bold,fontSize=15.sp,color=White)
                Text("Ultime ${form.size} · V / N / P",fontSize=11.sp,color=Muted)
            }
            Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
                form.forEach{result->
                    val color=resultColor(result)
                    Box(Modifier.size(29.dp).background(color.copy(alpha=.16f),RoundedCornerShape(8.dp)).border(1.dp,color.copy(alpha=.4f),RoundedCornerShape(8.dp)),contentAlignment=Alignment.Center){
                        Text(result,color=if(color==Red)RedText else color,fontWeight=FontWeight.Black,fontSize=13.sp,modifier=Modifier.clearAndSetSemantics{contentDescription=resultName(result)})
                    }
                }
            }
        }
        Text("${form.count{it=="V"}} vittorie · ${form.count{it=="N"}} pareggi · ${form.count{it=="P"}} sconfitte",fontSize=11.sp,color=Muted)
    }
}
@Composable private fun MatchDayActions(onOpen:()->Unit,onAlerts:()->Unit){
    BoxWithConstraints(Modifier.fillMaxWidth()){
        if(maxWidth<310.dp||LocalDensity.current.fontScale>=1.3f){
            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Button(onClick=onOpen,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("Apri Centro partita")}
                OutlinedButton(onClick=onAlerts,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("Imposta avvisi")}
            }
        }else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Button(onClick=onOpen,modifier=Modifier.weight(1.5f).heightIn(min=48.dp)){Text("Apri Centro partita",textAlign=TextAlign.Center)}
            OutlinedButton(onClick=onAlerts,modifier=Modifier.weight(1f).heightIn(min=48.dp)){Text("Imposta avvisi",textAlign=TextAlign.Center)}
        }
    }
}

@Composable private fun MatchDayFormRow(team:String,logoId:Int,form:List<String>,detail:String){
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)){
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            TeamBadge(team,30,logoId)
            Column(Modifier.weight(1f)){
                Text(team,color=White,fontWeight=FontWeight.Bold)
                Text(detail,color=Muted,fontSize=11.sp)
            }
        }
        if(form.isNotEmpty()){
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(7.dp)){
                form.forEach{result->
                    val color=resultColor(result)
                    Box(Modifier.sizeIn(minWidth=36.dp,minHeight=36.dp).background(color.copy(alpha=.15f),RoundedCornerShape(10.dp))
                        .border(1.dp,color.copy(alpha=.35f),RoundedCornerShape(10.dp)).padding(8.dp),contentAlignment=Alignment.Center){
                        Text(result,color=if(color==Red)RedText else color,fontWeight=FontWeight.Black,fontSize=15.sp,
                            modifier=Modifier.clearAndSetSemantics{contentDescription=resultName(result)})
                    }
                }
            }
        }else Text("Forma non disponibile",color=Muted,fontSize=12.sp)
    }
}

/** Only composed while result details are visible. Never treat a partial Milan
 * calendar as the opponent's fixture history. */
@Composable private fun MatchDayPreview(c:MainActivity,m:Match,snapshot:Snapshot){
    val now=System.currentTimeMillis()
    var table by remember(detailKey(m),m.kickoff){mutableStateOf<MatchDayTable?>(null)}
    var checking by remember(detailKey(m),m.kickoff){mutableStateOf(false)}
    val eligible=matchDayTableEligible(m,now,false)
    LaunchedEffect(detailKey(m),m.kickoff,eligible,snapshot.updated){
        if(!eligible){table=null;checking=false;return@LaunchedEffect}
        checking=true
        try{table=Repository.matchDayTable(c,m,false)}
        catch(e:Exception){if(e is CancellationException)throw e;table=null}
        finally{checking=false}
    }
    val observed=table?.takeIf{eligible&&it.season==seasonAt(now)&&it.observedAt in 1L..now}
    val comparison=matchDayComparison(m,observed?.rows.orEmpty(),false)
    val homeMilan=milanIsHome(m)
    val teams=listOf(m.home to m.homeLogoId,m.away to m.awayLogoId)
    Section("Forma recente"){
        if(checking&&observed==null)Text("In controllo · forma di campionato",color=Muted,fontSize=12.sp)
        teams.forEachIndexed{i,(team,logoId)->
            // A single, unambiguous table row can contribute league form.
            val standing=matchDayStandingForTeam(team,comparison)
            val leagueForm=parseLeagueForm(standing?.form.orEmpty())
            val isMilan=if(i==0)homeMilan else !homeMilan
            val archiveForm=if(isMilan&&leagueForm.isEmpty())
                recentVerifiedForm(snapshot.matches,team,minOf(now,m.kickoff)) else emptyList()
            val form=leagueForm.ifEmpty{archiveForm}
            val caption=when{
                leagueForm.isNotEmpty()->"Campionato · ${leagueForm.size} risultati · ${observed?.source.orEmpty()}"
                archiveForm.isNotEmpty()->"Archivio Milan · ${archiveForm.size} risultati disponibili" + if(snapshot.stale)" · ultimo dato" else ""
                else->"Sequenza non fornita dalla fonte"
            }
            MatchDayFormRow(team,logoId,form,caption)
            if(i==0)HorizontalDivider(color=Line)
        }
        Text("V vittoria · N pareggio · P sconfitta",color=Muted,fontSize=11.sp)
    }
    Section("Confronto in classifica"){
        when{
            !eligible->Text("Classifica di confronto disponibile solo per la prossima gara di Serie A della stagione corrente.",color=Muted,fontSize=12.sp)
            checking&&observed==null->Text("Classifica in controllo…",color=Muted,fontSize=12.sp)
            observed==null||comparison.isEmpty()->Text("Classifica non disponibile dalla fonte.",color=Muted,fontSize=12.sp)
            else->{
                Text("Serie A · ${observed.source} · ${formatDate(observed.observedAt)}",color=Muted,fontSize=11.sp)
                comparison.forEach{row->
                    val isMilan=sameTeam(row.team,"Milan")
                    Column(Modifier.fillMaxWidth().background(if(isMilan)Red.copy(alpha=.12f)else Bg,RoundedCornerShape(10.dp))
                        .padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            Text("#${row.rank}",color=if(isMilan)RedText else Muted,fontWeight=FontWeight.Bold)
                            TeamBadge(row.team,30,row.logoId)
                            Text(row.team,modifier=Modifier.weight(1f),fontWeight=FontWeight.Bold,color=White)
                        }
                        Text("${row.played} giocate  ·  ${row.points} punti",color=White,fontSize=13.sp)
                    }
                }
                if(comparison.size!=2)Text("Confronto parziale: manca una delle due squadre.",color=Gold,fontSize=12.sp)
            }
        }
    }
}

@Composable private fun KickoffCountdown(kickoff:Long){
    var now by remember(kickoff){mutableLongStateOf(System.currentTimeMillis())}
    LaunchedEffect(kickoff){while(isActive){now=System.currentTimeMillis();delay(30000)}}
    if(kickoff<=0||kickoff<=now)return
    val countdown=widgetCountdown(kickoff-now)
    Row(Modifier.fillMaxWidth().background(Color.Black.copy(alpha=.22f),RoundedCornerShape(12.dp)).padding(horizontal=12.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically){
        Text("Al calcio d'inizio",modifier=Modifier.weight(1f),fontSize=11.sp,color=Muted)
        Text(countdown,color=Gold,fontWeight=FontWeight.Black,fontSize=17.sp)
    }
}
private fun matchDay(time:Long)=if(time<=0)"Data da definire" else Instant.ofEpochMilli(time).atZone(ZoneId.of("Europe/Rome")).format(DateTimeFormatter.ofPattern("EEE d MMM",Locale.ITALIAN))
private fun matchClock(time:Long)=if(time<=0)"—" else Instant.ofEpochMilli(time).atZone(ZoneId.of("Europe/Rome")).format(DateTimeFormatter.ofPattern("HH:mm",Locale.ITALIAN))
@Composable private fun StatusPill(label:String,color:Color=Muted){
    Row(Modifier.background(color.copy(alpha=.12f),RoundedCornerShape(6.dp)).padding(horizontal=8.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically){
        if(color==Green||color==Red){Box(Modifier.size(6.dp).background(color,CircleShape));Spacer(Modifier.width(5.dp))}
        Text(label,color=if(color==Red)RedText else color,fontSize=11.sp,fontWeight=FontWeight.SemiBold,modifier=Modifier.clearAndSetSemantics{contentDescription=resultName(label)})
    }
}
@Composable private fun DataStatus(snap:Snapshot,remaining:Int?){
    Row(Modifier.fillMaxWidth().background(Panel,CardShape).border(1.dp,Line,CardShape).padding(12.dp),verticalAlignment=Alignment.CenterVertically){
        Box(Modifier.size(8.dp).background(if(snap.stale||snap.updated==0L)Color(0xFFF0B56D) else Green,CircleShape))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)){
            Text(snap.source.ifBlank{"Fonte non disponibile"},fontWeight=FontWeight.SemiBold,fontSize=12.sp,color=White)
            Text(if(snap.updated>0) "Aggiornato · ${matchClock(snap.updated)}" else "In attesa di dati",color=Muted,fontSize=11.sp)
            if(snap.stale)Text(snap.note.ifBlank{"Dati non aggiornati"},color=Color(0xFFF0B56D),fontSize=11.sp)
        }
        Column(horizontalAlignment=Alignment.End){
            Text("API-Football",fontSize=10.sp,color=Muted)
            Text(remaining?.let{"$it richieste"}?:"Quota non nota",fontSize=11.sp,color=Muted)
        }
    }
}
@Composable private fun MatchCard(m:Match,hidden:Boolean,onOpen:()->Unit,hero:Boolean=false,interactive:Boolean=true,snapshot:Snapshot?=null,visibleSince:Long=0L){
    val concealed=hidden&&!m.scheduled
    val badge=if(concealed)"Risultato nascosto" else if(m.live)localStatus(m) else if(m.finished)"Finale · ${matchDay(m.kickoff)}" else if(m.scheduled)matchDay(m.kickoff) else localStatus(m)
    val shape=CardShape
    val cardModifier=Modifier.fillMaxWidth().clip(shape).border(1.dp,if(hero)Red.copy(alpha=.35f) else Line,shape).then(if(interactive)Modifier.clickable(role=Role.Button,onClickLabel="Apri centro partita",onClick=onOpen)else Modifier)
    Box(cardModifier.background(if(hero)Color(0xFF1E141B) else Panel)){
        if(hero)Canvas(Modifier.matchParentSize()){
            val w=size.width;val h=size.height
            drawRect(Brush.horizontalGradient(listOf(Color(0xFF181B22),Color(0xFF28151E))))
            for(i in 0..5){
                val x=w*.55f+i*w*.13f
                drawLine(Red.copy(alpha=.055f),Offset(x,0f),Offset(x-h*.45f,h),strokeWidth=w*.065f)
            }
        }
        Column(Modifier.padding(if(hero)15.dp else 12.dp),verticalArrangement=Arrangement.spacedBy(if(hero)11.dp else 8.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                Text(m.competition,Modifier.weight(1f),color=if(hero)White else Muted,fontSize=12.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                val result=if(!concealed&&!hero)resultForMilan(m) else null
                if(result!=null)StatusPill(result,resultColor(result))
                Spacer(Modifier.width(4.dp))
                StatusPill(badge,if(m.live&&!concealed)Red else if(hero&&m.scheduled)Gold else Muted)
            }
            if(hero){
                BoxWithConstraints(Modifier.fillMaxWidth()){
                    val stack=stackHeroScore(maxWidth.value,LocalDensity.current.fontScale)
                    if(stack){
                        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp),horizontalAlignment=Alignment.CenterHorizontally){
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                HeroTeam(m.home,m.homeLogoId,Modifier.weight(1f))
                                HeroTeam(m.away,m.awayLogoId,Modifier.weight(1f))
                            }
                            HeroScore(m,concealed,snapshot,visibleSince,Modifier.fillMaxWidth())
                        }
                    }else{
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            HeroTeam(m.home,m.homeLogoId,Modifier.weight(1f))
                            HeroScore(m,concealed,snapshot,visibleSince,Modifier.weight(1.05f))
                            HeroTeam(m.away,m.awayLogoId,Modifier.weight(1f))
                        }
                    }
                }
                if(m.scheduled&&m.kickoff>0)KickoffCountdown(m.kickoff)
                if(m.live&&!concealed&&snapshot!=null&&snapshot.active?.let{equivalent(it,m)}==true){
                    val now=System.currentTimeMillis()
                    val stale=widgetLiveIsStale(snapshot,m,now)
                    Text(if(snapshot.updated>0L&&snapshot.updated<=now)
                        (if(stale)"Ultimo dato calendario" else "Calendario aggiornato")+" · "+formatDate(snapshot.updated)
                        else "Aggiornamento calendario non disponibile",
                        color=if(stale)Gold else Muted,fontSize=11.sp,modifier=Modifier.fillMaxWidth(),textAlign=TextAlign.Center)
                }
                if(m.venue.isNotBlank()||m.tv.isNotBlank())Text(listOf(m.venue,m.tv.takeIf{it.isNotBlank()}?.let{"TV · $it"}.orEmpty()).filter{it.isNotBlank()}.joinToString(" · "),color=Muted,fontSize=12.sp)
                if(interactive){
                    HorizontalDivider(color=Color.White.copy(alpha=.10f))
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text("Centro partita",Modifier.weight(1f),color=White,fontWeight=FontWeight.SemiBold,fontSize=13.sp);Icon(Icons.Default.KeyboardArrowRight,null,tint=RedText)}
                }
            }else{
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)){
                        listOf(m.home,m.away).forEach{team->Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){TeamBadge(team,30,if(team==m.home)m.homeLogoId else m.awayLogoId);Text(team,fontSize=14.sp,fontWeight=FontWeight.SemiBold,modifier=Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis)}}
                    }
                    if(m.scheduled){Text(matchClock(m.kickoff),color=White,fontWeight=FontWeight.Bold,fontSize=18.sp)}
                    else Column(Modifier.clearAndSetSemantics{contentDescription=matchScoreName(m,concealed,allowPartial=true)},horizontalAlignment=Alignment.End,verticalArrangement=Arrangement.spacedBy(8.dp)){Text(if(concealed)"••" else m.homeGoals?.toString()?:"–",fontSize=19.sp,fontWeight=FontWeight.Black);Text(if(concealed)"••" else m.awayGoals?.toString()?:"–",fontSize=19.sp,fontWeight=FontWeight.Black)}
                    if(interactive)Icon(Icons.Default.KeyboardArrowRight,null,tint=Muted,modifier=Modifier.size(18.dp))
                }
            }
        }
    }
}
@Composable private fun HeroTeam(team:String,logoId:Int,modifier:Modifier){
    Column(modifier,horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)){
        TeamBadge(team,56,logoId)
        Text(team,fontSize=15.sp,color=White,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
    }
}
@Composable private fun HeroScore(m:Match,concealed:Boolean,snapshot:Snapshot?,visibleSince:Long,modifier:Modifier){
    Column(modifier,horizontalAlignment=Alignment.CenterHorizontally){
        val pulse=liveScorePulse(snapshot,m,visibleSince,concealed)
        val scoreSemantics=if(m.scheduled)Modifier else Modifier.clearAndSetSemantics{contentDescription=matchScoreName(m,concealed)}
        Text(if(concealed)"•• – ••" else if(m.scheduled)matchClock(m.kickoff) else m.score,
            fontSize=if(m.scheduled)32.sp else 36.sp,color=White,fontWeight=FontWeight.Black,textAlign=TextAlign.Center,
            modifier=scoreSemantics.background(Red.copy(alpha=.22f*pulse),RoundedCornerShape(8.dp)))
        Text(if(m.scheduled)"Calcio d'inizio" else if(concealed)"No spoiler" else if(m.live)"LIVE" else "Risultato",
            color=if(m.live&&!concealed)RedText else Muted,fontSize=10.sp,textAlign=TextAlign.Center)
    }
}
@Composable private fun Toggle(label:String,checked:Boolean,onChange:(Boolean)->Unit){
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).toggleable(value=checked,role=Role.Switch,onValueChange=onChange),verticalAlignment=Alignment.CenterVertically){Text(label,Modifier.weight(1f));Switch(checked,onCheckedChange=null)}
}
private data class DetailMotionCue(val section:DetailSection,val visibleSince:Long,val serial:Int,val tab:Boolean)
private val detailSections=listOf(DetailSection.EVENTS,DetailSection.STATS,DetailSection.LINEUPS)
private val detailLabels=listOf("Cronaca","Statistiche","Formazioni")
private fun detailStatusColor(freshness:DetailFreshness)=when(freshness){
    DetailFreshness.RECEIVED->Green
    DetailFreshness.LAST_KNOWN,DetailFreshness.UNVERIFIED->Gold
    else->Muted
}
@Composable private fun DetailTabs(page:Int,detail:MatchDetail,loading:Boolean,failed:Boolean,onSelect:(Int)->Unit){
    BoxWithConstraints(Modifier.fillMaxWidth()){
        if(maxWidth<310.dp||LocalDensity.current.fontScale>=1.3f){
            // Stacked controls avoid clipping the names or states at large text sizes.
            Column(Modifier.fillMaxWidth().selectableGroup(),verticalArrangement=Arrangement.spacedBy(6.dp)){
                detailLabels.forEachIndexed{i,label->
                    val status=detailFreshness(detail,detailSections[i],loading,failed)
                    val selected=i==page
                    Column(Modifier.fillMaxWidth().heightIn(min=48.dp).clip(RoundedCornerShape(12.dp))
                        .background(if(selected)Red.copy(alpha=.14f) else Panel)
                        .border(1.dp,if(selected)Red else Line,RoundedCornerShape(12.dp))
                        .selectable(selected=selected,role=Role.Tab,onClick={onSelect(i)}).padding(horizontal=14.dp,vertical=8.dp),
                        verticalArrangement=Arrangement.spacedBy(2.dp)){
                        Text(label,fontWeight=if(selected)FontWeight.Bold else FontWeight.Medium,color=White,fontSize=14.sp)
                        Text(status.label,color=detailStatusColor(status),fontSize=12.sp)
                    }
                }
            }
        }else{
            TabRow(selectedTabIndex=page,containerColor=Panel,contentColor=RedText){
                detailLabels.forEachIndexed{i,label->
                    val status=detailFreshness(detail,detailSections[i],loading,failed)
                    Tab(selected=page==i,onClick={onSelect(i)},text={
                        Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp)){
                            Text(label,fontSize=12.sp,fontWeight=if(page==i)FontWeight.Bold else FontWeight.Medium,color=White,textAlign=TextAlign.Center)
                            Text(status.label,fontSize=10.sp,color=detailStatusColor(status),textAlign=TextAlign.Center)
                        }
                    })
                }
            }
        }
    }
}
@Composable private fun DetailView(c:MainActivity,m:Match,hidden:Boolean,snapshot:Snapshot,visibleSince:Long,onReveal:()->Unit,onCalendar:()->Unit,onRefreshMatch:(Boolean)->Unit){
    MatchCard(m,hidden,{},hero=true,interactive=false,snapshot=snapshot,visibleSince=visibleSince)
    if(m.scheduled)OutlinedButton(onClick=onCalendar,modifier=Modifier.fillMaxWidth()){Text("Aggiungi al calendario")}
    if(hidden){
        Section("No spoiler"){Text("Cronaca, statistiche e formazioni sono nascoste per evitare anticipazioni.",color=Muted)
            Button(onClick=onReveal){Text("Mostra dettagli della partita")}}
        return
    }
    val key=detailKey(m)
    var detail by remember(key){mutableStateOf(MatchDetail())}
    var error by remember(key){mutableStateOf("")}
    var loading by remember(key){mutableStateOf(true)}
    var page by remember(key){mutableIntStateOf(if(m.scheduled)2 else 0)}
    var manual by remember(key){mutableIntStateOf(0)}
    var manualHandled by remember(key){mutableIntStateOf(0)}
    var motionSerial by remember(key){mutableIntStateOf(0)}
    var motionCue by remember(key){mutableStateOf<DetailMotionCue?>(null)}
    val motion=remember(key){Animatable(0f)}
    val latestVisibleSince=rememberUpdatedState(visibleSince)
    val latestSnapshot=rememberUpdatedState(snapshot)
    fun requestMotion(section:DetailSection,epoch:Long,tab:Boolean){
        motionCue=DetailMotionCue(section,epoch,++motionSerial,tab)
    }
    LaunchedEffect(key,motionCue,visibleSince){
        motion.snapTo(0f)
        val cue=motionCue
        if(cue!=null&&cue.visibleSince==visibleSince&&visibleSince>0&&ValueAnimator.areAnimatorsEnabled()){
            motion.snapTo(1f)
            motion.animateTo(0f,tween(if(cue.tab)190 else 380))
        }
    }
    LaunchedEffect(key,m.status,m.homeGoals,m.awayGoals,manual){
        var force=manual>manualHandled
        manualHandled=manual
        while(isActive){
            val before=detail
            val beforeFailed=error.isNotBlank()
            if(motionCue?.tab==false)motionCue=null
            val sectionAtStart=detailSections[page]
            val epochAtStart=latestVisibleSince.value
            loading=true;error=""
            try{
                val nearKickoff=m.scheduled&&m.kickoff>0&&m.kickoff-System.currentTimeMillis() in -90*60_000L..15*60_000L
                if(force||m.live||nearKickoff)onRefreshMatch(force)
                val received=Repository.detail(c,m,force=force)
                detail=received
                val now=System.currentTimeMillis()
                val snap=latestSnapshot.value
                if(!beforeFailed&&epochAtStart==latestVisibleSince.value&&sectionAtStart==detailSections[page]&&
                    detailRefreshMotion(before,received,sectionAtStart,epochAtStart,now,
                        !snap.stale&&!widgetLiveIsStale(snap,m,now),ValueAnimator.areAnimatorsEnabled())){
                    requestMotion(sectionAtStart,epochAtStart,false)
                }
            }catch(e:Exception){if(e is CancellationException)throw e;error="Dettagli non aggiornati";if(motionCue?.tab==false)motionCue=null}
            finally{loading=false}
            force=false
            if(m.finished||(!m.live&&!m.scheduled))break
            delay(matchCenterCacheMillis(m,System.currentTimeMillis()))
        }
    }
    fun selectDetailPage(next:Int){
        if(next!=page){
            val animate=detailTabMotion(detailSections[page],detailSections[next],!loading||detail.hasData,
                visibleSince,ValueAnimator.areAnimatorsEnabled())
            page=next
            if(animate)requestMotion(detailSections[next],visibleSince,true)else motionCue=null
        }
    }
    DetailTabs(page,detail,loading,error.isNotBlank(),::selectDetailPage)
    Section("Aggiornamento partita"){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                Text(if(m.live)"Aggiornamento automatico in diretta" else if(m.scheduled)"Le formazioni arrivano dalla fonte dati" else "Dati conclusivi della partita",
                    color=White,fontWeight=FontWeight.SemiBold,fontSize=13.sp)
                Text(if(detail.attemptedAt>0)"Ultimo controllo · "+formatDate(detail.attemptedAt) else "Dati forniti dalle fonti configurate",color=Muted,fontSize=11.sp)
            }
            IconButton(onClick={manual++},enabled=!loading){Icon(Icons.Default.Refresh,"Aggiorna centro partita",tint=RedText)}
        }
        if(loading)LinearProgressIndicator(Modifier.fillMaxWidth())
        if(error.isNotBlank())Text(error,color=Gold,fontSize=12.sp)
        if(!loading&&!detail.hasData)Text("Nessun dettaglio disponibile dalla fonte. Non tutti i feed offrono cronaca, statistiche o formazioni.",color=Muted,fontSize=12.sp)
    }
    val cue=motionCue
    val activeCue=cue!=null&&cue.visibleSince==visibleSince&&visibleSince>0&&cue.section==detailSections[page]&&ValueAnimator.areAnimatorsEnabled()
    // Never crossfade outgoing content. The new tab is readable immediately; a refresh only accents a small status line.
    val accent=if(activeCue&&cue?.tab==false&&!loading&&error.isBlank()&&
        detailFreshness(detail,detailSections[page],false,false)==DetailFreshness.RECEIVED)motion.value else 0f
    Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(lerp(Line,RedText,accent)))
    if(!loading||detail.hasData)Column(Modifier.fillMaxWidth().graphicsLayer{
        translationY=if(activeCue&&cue?.tab==true&&ValueAnimator.areAnimatorsEnabled())6.dp.toPx()*motion.value else 0f
    },verticalArrangement=Arrangement.spacedBy(12.dp)){
    when(page){
        0->Section("Cronaca"){
            DetailSource(detail,DetailSection.EVENTS,loading,error.isNotBlank())
            if(detail.events.isEmpty())Text(if(m.scheduled)"La cronaca sarà disponibile quando la fonte pubblicherà gli eventi." else "Cronaca non disponibile dalla fonte.",color=Muted)
            detail.events.sortedByDescending(::eventMinuteOrder).forEach{e->
                Row(verticalAlignment=Alignment.Top){
                    Box(Modifier.width(47.dp).background(Red.copy(alpha=.12f),RoundedCornerShape(8.dp)).padding(vertical=7.dp),contentAlignment=Alignment.Center){Text(e.minute.takeIf{it.isNotBlank()}?.let{"$it'"}?:"—",color=RedText,fontSize=12.sp,fontWeight=FontWeight.Bold)}
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)){
                        Text(listOf(eventTypeItalian(e.type),e.player).filter{it.isNotBlank()}.joinToString(" · "),fontWeight=FontWeight.SemiBold,fontSize=14.sp)
                        Text(listOf(e.team,eventTypeItalian(e.detail)).filter{it.isNotBlank()}.joinToString(" · "),color=Muted,fontSize=12.sp)
                    }
                }
                HorizontalDivider(color=Line)
            }
        }
        1->{
            val homeColor=if(milanIsHome(m))Red else Color(0xFF75A6EF)
            val awayColor=if(milanIsHome(m))Color(0xFF75A6EF) else Red
            Section("Statistiche partita"){
                DetailSource(detail,DetailSection.STATS,loading,error.isNotBlank())
                if(detail.stats.isEmpty())Text(if(m.scheduled)"Statistiche disponibili solo dopo il calcio d’inizio, se fornite." else "Statistiche non disponibili dalla fonte.",color=Muted)
                else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    Text(m.home,modifier=Modifier.weight(1f),fontSize=13.sp,fontWeight=FontWeight.Bold,color=if(milanIsHome(m))RedText else homeColor)
                    Text(m.away,modifier=Modifier.weight(1f),textAlign=TextAlign.End,fontSize=13.sp,fontWeight=FontWeight.Bold,color=if(milanIsHome(m))awayColor else RedText)
                }
                matchDayOrderedStats(detail.stats).forEach{st->
                    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)){
                        Text(statLabelItalian(st.label),color=Muted,fontSize=13.sp,modifier=Modifier.fillMaxWidth(),textAlign=TextAlign.Center)
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                            Text(st.home,fontWeight=FontWeight.Black,modifier=Modifier.weight(1f))
                            Text(st.away,fontWeight=FontWeight.Black,modifier=Modifier.weight(1f),textAlign=TextAlign.End)
                        }
                        comparableStatRatio(st.home,st.away)?.let{ratio->
                            LinearProgressIndicator(progress={ratio},modifier=Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)),color=homeColor,trackColor=awayColor)
                        }
                    }
                }
            }
            if(!m.scheduled){
                Section("Mappa tiri"){
                    Text("Non disponibile dalla fonte",color=Gold,fontWeight=FontWeight.SemiBold)
                    Text("Le fonti attuali forniscono i totali dei tiri, non le coordinate. Nessuna posizione viene stimata.",color=Muted,fontSize=12.sp)
                }
                detail.events.filter{eventMinuteOrder(it)>=0}.maxByOrNull(::eventMinuteOrder)?.let{event->
                    Section("Ultimo evento disponibile"){
                        DetailSource(detail,DetailSection.EVENTS,loading,error.isNotBlank())
                        Text(listOf("${event.minute}′",eventTypeItalian(event.type),event.player).filter{it.isNotBlank()}.joinToString(" · "),fontWeight=FontWeight.Bold)
                        Text(event.team,color=Muted,fontSize=12.sp)
                        TextButton(onClick={selectDetailPage(0)}){Text("Apri cronaca");Icon(Icons.Default.KeyboardArrowRight,null)}
                    }
                }
            }
        }
        else->{
            Section("Formazioni"){
                DetailSource(detail,DetailSection.LINEUPS,loading,error.isNotBlank())
                if(detail.lineups.isEmpty())Text("Formazioni non ancora disponibili dalla fonte.",color=Muted)
                else if(detail.lineups.size<2||detail.lineups.any{it.starters.size<11})Text("Elenco parziale fornito dalla fonte. Non indica una formazione completa.",color=Gold,fontSize=12.sp)
            }
            detail.lineups.sortedBy{if(sameTeam(it.team,m.home))0 else 1}.forEach{l->
                Section(listOf(l.team,l.formation).filter{it.isNotBlank()}.joinToString(" · ")){
                    Text(if(l.starters.size>=11)"Titolari" else "Giocatori disponibili",fontWeight=FontWeight.Bold)
                    Pitch(l)
                    l.starters.forEach{player->Text(player)}
                    if(l.substitutes.isNotEmpty()){
                        HorizontalDivider();Text("Panchina",fontWeight=FontWeight.Bold)
                        l.substitutes.forEach{Text(it,color=Muted)}
                    }
                }
            }
        }
    }
    }
}
@Composable private fun DetailSource(detail:MatchDetail,section:DetailSection,loading:Boolean,failed:Boolean){
    val status=detailFreshness(detail,section,loading,failed)
    val origin=detail.origins[section]
    if(origin!=null&&(status==DetailFreshness.RECEIVED||status==DetailFreshness.LAST_KNOWN)){
        Text((if(status==DetailFreshness.LAST_KNOWN)"Ultimo dato disponibile" else "Fonte")+": "+origin.source+" · "+formatDate(origin.observedAt),
            fontSize=12.sp,color=if(status==DetailFreshness.LAST_KNOWN)Gold else Muted)
    }else if(status==DetailFreshness.UNVERIFIED){Text("Fonte o data di osservazione non indicata",fontSize=12.sp,color=Gold)}
}
@Composable private fun Pitch(l:TeamLineup){
    val rows=l.positioned.mapNotNull{p->p.grid.substringBefore(":").toIntOrNull()?.let{it to p}}.groupBy({it.first},{it.second})
    if(rows.isEmpty())return
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF17432E))){
        Canvas(Modifier.matchParentSize()){
            val w=size.width;val h=size.height;val inset=10.dp.toPx();val mark=Color.White.copy(alpha=.22f);val sw=1.2.dp.toPx()
            for(i in 0..7){if(i%2==0)drawRect(Color.White.copy(alpha=.025f),Offset(0f,i*h/8),Size(w,h/8))}
            if(w>2*inset&&h>2*inset){
                drawRect(mark,Offset(inset,inset),Size(w-2*inset,h-2*inset),style=Stroke(sw))
                drawLine(mark,Offset(inset,h/2),Offset(w-inset,h/2),strokeWidth=sw)
                drawCircle(mark,radius=minOf(w,h)*.12f,center=Offset(w/2,h/2),style=Stroke(sw))
                drawRect(mark,Offset(w*.23f,inset),Size(w*.54f,h*.14f),style=Stroke(sw))
                drawRect(mark,Offset(w*.23f,h-inset-h*.14f),Size(w*.54f,h*.14f),style=Stroke(sw))
            }
        }
        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(22.dp)){
        rows.toSortedMap(compareByDescending{it}).values.forEach{players->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){
                players.sortedBy{it.grid.substringAfter(":").toIntOrNull()?:0}.forEach{p->
                    Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally){
                        Box(Modifier.size(29.dp).background(Red,RoundedCornerShape(20.dp)),contentAlignment=Alignment.Center){Text(p.number?.toString()?:"–",color=Bg,fontSize=12.sp,fontWeight=FontWeight.Bold)}
                        Text(p.name.substringAfterLast(" "),fontSize=10.sp,maxLines=2)
                    }
                }
            }
        }
        }
    }
}
@Composable private fun TableView(c:MainActivity){
    var rows by remember{mutableStateOf(emptyList<Standing>())};var loading by remember{mutableStateOf(true)}
    var error by remember{mutableStateOf("")}
    LaunchedEffect(Unit){try{rows=Repository.standings(c)}catch(e:Exception){if(e is CancellationException)throw e;error="Classifica non disponibile"}finally{loading=false}}
    Section("Serie A"){
        if(loading)LinearProgressIndicator(Modifier.fillMaxWidth())
        if(error.isNotBlank())Text(error,color=RedText)
        if(rows.isEmpty()&&!loading)Text("Serve una fonte con classifica disponibile.",color=Muted)
        if(rows.isNotEmpty()){
            val fullTable=rows.map{it.rank}.toSet()==(1..20).toSet()
            if(fullTable){
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    StatusPill("1–4 · alta",Green);StatusPill("5–6 · Europa",Gold);StatusPill("18–20 · coda",Red)
                }
                Text("Fasce indicative: la qualificazione europea dipende dai regolamenti.",color=Muted,fontSize=10.sp)
            }
            Row(Modifier.fillMaxWidth().padding(horizontal=6.dp),verticalAlignment=Alignment.CenterVertically){Text("#",Modifier.width(26.dp),color=Muted,fontSize=11.sp);Text("Squadra",Modifier.weight(1f),color=Muted,fontSize=11.sp);Text("G",Modifier.width(28.dp),color=Muted,fontSize=11.sp,textAlign=TextAlign.Center);Text("DR",Modifier.width(32.dp),color=Muted,fontSize=11.sp,textAlign=TextAlign.Center);Text("Pt",Modifier.width(30.dp),color=Muted,fontSize=11.sp,textAlign=TextAlign.End)}
            rows.forEach{r->
                val isMilan=r.team.equals("AC Milan",true)||r.team.equals("Milan",true)
                Row(Modifier.fillMaxWidth().background(if(isMilan)Red.copy(alpha=.16f) else Color.Transparent,RoundedCornerShape(8.dp)).padding(horizontal=6.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically){
                    val rankColor=when{fullTable&&r.rank<=4->Green;fullTable&&r.rank in 5..6->Gold;fullTable&&r.rank>=18->Red;else->Muted}
                    Row(Modifier.width(26.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(3.dp)){
                        if(rankColor!=Muted)Box(Modifier.width(3.dp).height(19.dp).background(rankColor,RoundedCornerShape(2.dp)))
                        Text("${r.rank}",fontSize=12.sp,color=if(isMilan||rankColor==Red)RedText else rankColor,fontWeight=FontWeight.Bold)
                    }
                    Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){TeamBadge(r.team,24,r.logoId);Text(r.team,fontSize=12.sp,fontWeight=if(isMilan)FontWeight.Bold else FontWeight.Medium,maxLines=2,overflow=TextOverflow.Ellipsis,modifier=Modifier.weight(1f))}
                    Text("${r.played}",Modifier.width(28.dp),fontSize=12.sp,textAlign=TextAlign.Center,color=Muted)
                    Text("${r.difference}",Modifier.width(32.dp),fontSize=12.sp,textAlign=TextAlign.Center,color=Muted)
                    Text("${r.points}",Modifier.width(30.dp),fontSize=14.sp,textAlign=TextAlign.End,fontWeight=FontWeight.Black,color=if(isMilan)RedText else White)
                }
                if(!isMilan)HorizontalDivider(color=Line)
            }
        }
    }
}
@Composable private fun TelegramSettings(s:Store,notify:(String)->Unit){
    var token by remember{mutableStateOf(s.secret("telegram"))};var chat by remember{mutableStateOf(s.chatId)};var enabled by remember{mutableStateOf(s.telegramEnabled)}
    val scope=rememberCoroutineScope()
    Section("Telegram diretto"){
        Text("Crea il tuo bot con @BotFather e avvia la chat. Il token è memorizzato con Android Keystore.",color=Muted,fontSize=13.sp)
        Toggle("Inoltra eventi",enabled){enabled=it;s.telegramEnabled=it}
        OutlinedTextField(token,{token=it},label={Text("Token bot")},singleLine=true,visualTransformation=PasswordVisualTransformation(),modifier=Modifier.fillMaxWidth())
        OutlinedTextField(chat,{chat=it},label={Text("Chat ID numerico")},singleLine=true,modifier=Modifier.fillMaxWidth())
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Button(onClick={runCatching{s.setSecret("telegram",token.trim());s.chatId=chat.trim()}.onSuccess{notify("Impostazioni salvate")}.onFailure{notify("Impossibile salvare credenziali")}}){Text("Salva")}
            OutlinedButton(onClick={scope.launch{try{withContext(Dispatchers.IO){Telegram.send(s,"Milan Partite 2 · notifica di prova")};notify("Messaggio di prova inviato")}catch(e:Exception){if(e is CancellationException)throw e;notify("Invio non riuscito: controlla configurazione salvata")}}}){Text("Invia test")}
        }
    }
}
@Composable private fun SettingsView(c:MainActivity,s:Store,available:AppUpdate?,updateJob:UpdateSession.Snapshot,checking:Boolean,lastCheck:Long,updateError:String?,onCheckUpdate:()->Unit,onOpenUpdate:(AppUpdate)->Unit,onSaved:()->Unit,onRestored:()->Unit,notify:(String)->Unit){
    var api by remember{mutableStateOf(s.secret("football"))};var secondary by remember{mutableStateOf(s.secret("secondary"))};var feed by remember{mutableStateOf(s.feed)}
    val scope=rememberCoroutineScope()
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")){uri->if(uri!=null)runCatching{c.contentResolver.openOutputStream(uri)!!.use{it.write(s.backup().toString(2).toByteArray())}}.onSuccess{notify("Backup salvato senza segreti")}.onFailure{notify("Backup non riuscito")}}
    val restore=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null)runCatching{val content=c.contentResolver.openInputStream(uri)!!.use{val b=ByteArray(65537);val out=java.io.ByteArrayOutputStream();while(out.size()<b.size){val n=it.read(b,0,minOf(8192,b.size-out.size()));if(n<0)break;out.write(b,0,n)};require(out.size()<=65536);out.toByteArray()};s.restore(JSONObject(content.toString(Charsets.UTF_8)));onRestored()}.onSuccess{notify("Preferenze ripristinate")}.onFailure{notify("File di backup non valido")}}
    var autoCheck by remember{mutableStateOf(UpdateMonitor.enabled(c))}
    var showNews by remember{mutableStateOf(false)}
    Section("Aggiornamento app"){
        Column(verticalArrangement=Arrangement.spacedBy(3.dp)){
            Text("Versione installata",color=Muted,fontSize=12.sp)
            Text(BuildConfig.VERSION_NAME,color=White,fontWeight=FontWeight.Bold,fontSize=18.sp)
        }
        val status=when{
            checking->"Controllo aggiornamenti…"
            updateJob.transfer.stage==UpdateTransferStage.DOWNLOADING->"Scaricamento in corso · ${updateJob.transfer.progress}%"
            updateJob.transfer.stage==UpdateTransferStage.INSTALLING->"Ultima verifica dell’APK…"
            else->null
        }
        val display=updateDisplay(available?.displayVersion,if(UpdateMonitor.fresh(c))lastCheck else 0,updateError,status)
        UpdateStatusPanel(display)
        Button(onClick=onCheckUpdate,enabled=!checking,modifier=Modifier.fillMaxWidth()){Text("Controlla aggiornamenti")}
        available?.let{u->
            Button(onClick={onOpenUpdate(u)},enabled=!checking,modifier=Modifier.fillMaxWidth()){Text("Dettagli aggiornamento")}
        }
        updateJob.update?.takeIf{it.identity!=available?.identity}?.let{u->
            OutlinedButton(onClick={onOpenUpdate(u)},enabled=!checking,modifier=Modifier.fillMaxWidth()){Text("Stato download ${u.displayVersion}")}
        }
        OutlinedButton(onClick={showNews=true},modifier=Modifier.fillMaxWidth()){Text("Novità")}
        HorizontalDivider(color=Line)
        Toggle("Controllo automatico",autoCheck){enabled->
            autoCheck=enabled;UpdateMonitor.setEnabled(c,enabled)
            if(enabled)UpdateWorker.schedule(c) else UpdateWorker.cancel(c)
        }
        Text(if(lastCheck>0)"Ultimo controllo riuscito · ${formatDate(lastCheck)}" else "Nessun controllo riuscito",color=Muted,fontSize=12.sp)
        Text("Controllo all’avvio e periodico, senza download automatico.",color=Muted,fontSize=12.sp)
        Text("Il controllo include le versioni di collaudo compatibili. Puoi rimandare per 24 ore o saltare una sola versione. Il controllo manuale resta sempre disponibile. Download e installazione richiedono due azioni esplicite.",color=Muted,fontSize=13.sp)
    }
    if(showNews)ChangelogDialog(onDismiss={showNews=false})
    Section("Fonti dati"){
        Text("LiveScore MCP · attivo automaticamente",color=Green)
        OutlinedButton(onClick={c.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://football-mania.com/team/ac-milan-11938")))}){Text("Fonte dati Football Mania")}
        OutlinedTextField(api,{api=it},label={Text("Chiave API-Football")},singleLine=true,visualTransformation=PasswordVisualTransformation(),modifier=Modifier.fillMaxWidth())
        OutlinedTextField(secondary,{secondary=it},label={Text("Token alternativo football-data.org")},singleLine=true,visualTransformation=PasswordVisualTransformation(),modifier=Modifier.fillMaxWidth())
        OutlinedTextField(feed,{feed=it},label={Text("Feed HTTPS autorizzato (opzionale)")},singleLine=true,modifier=Modifier.fillMaxWidth())
        Text("Calendario e classifica: LiveScore MCP (football-mania.com), senza chiave. API-Football è opzionale per la diretta; con Free non viene richiesta la stagione intera.",color=Muted,fontSize=13.sp)
        Button(onClick={if(feed.isNotBlank()&&!feed.startsWith("https://"))notify("Il feed deve usare HTTPS")else runCatching{
            val changed=api.trim()!=s.secret("football");s.setSecret("football",api.trim());s.setSecret("secondary",secondary.trim());s.feed=feed.trim();if(changed){s.cooldown=0;s.remaining=null}
        }.onSuccess{notify("Fonti salvate");onSaved()}.onFailure{notify("Impossibile salvare credenziali")}},modifier=Modifier.fillMaxWidth()){Text("Salva e aggiorna")}
        OutlinedButton(onClick={scope.launch{try{
            if(api.isBlank()){notify("Inserisci la chiave API-Football");return@launch}
            notify(withContext(Dispatchers.IO){ApiFootball(api.trim()).testKey()})
        }catch(e:Exception){if(e is CancellationException)throw e;notify(if(e is ApiFailure)e.message.orEmpty() else "Verifica chiave non riuscita")}}},modifier=Modifier.fillMaxWidth()){Text("Verifica chiave API")}
    }
    Section("Backup impostazioni"){
        Text("Esportazione delle preferenze. Chiavi API, bot, chat ID e credenziali non vengono esportati.",color=Muted)
        OutlinedButton(onClick={export.launch("milan-partite-preferenze.json")},modifier=Modifier.fillMaxWidth()){Text("Esporta")}
        OutlinedButton(onClick={restore.launch(arrayOf("application/json","text/plain"))},modifier=Modifier.fillMaxWidth()){Text("Importa")}
    }
}

@Composable private fun UpdateStatusPanel(display:UpdateDisplay){
    val tone=when(display.kind){
        UpdateStatusKind.AVAILABLE->Red
        UpdateStatusKind.CURRENT->Green
        UpdateStatusKind.ERROR->Gold
        UpdateStatusKind.BUSY,UpdateStatusKind.UNKNOWN->Muted
    }
    Surface(
        modifier=Modifier.fillMaxWidth(),
        shape=RoundedCornerShape(12.dp),
        color=tone.copy(alpha=.10f),
        border=BorderStroke(1.dp,tone.copy(alpha=.35f))
    ){
        Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
            if(display.kind==UpdateStatusKind.BUSY)CircularProgressIndicator(Modifier.size(16.dp),color=Red,strokeWidth=2.dp)
            Text(display.text,color=if(display.kind==UpdateStatusKind.UNKNOWN)Muted else White,fontSize=13.sp,fontWeight=FontWeight.SemiBold)
        }
    }
}
@Composable private fun ChangelogDialog(onDismiss:()->Unit){
    AlertDialog(
        onDismissRequest=onDismiss,
        title={Text("Novità",fontWeight=FontWeight.Bold)},
        text={
            Column(Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(14.dp)){
                milanChangelog.forEachIndexed{index,release->
                    if(index>0)HorizontalDivider(color=Line)
                    Column(verticalArrangement=Arrangement.spacedBy(5.dp)){
                        Text(release.version,color=RedText,fontWeight=FontWeight.Bold,fontSize=16.sp)
                        Text(release.date,color=Muted,fontSize=12.sp)
                        release.items.forEach{item->
                            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                Text("•",color=RedText,fontWeight=FontWeight.Bold)
                                Text(item,color=White,fontSize=13.sp,modifier=Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        },
        confirmButton={TextButton(onClick=onDismiss){Text("Chiudi")}}
    )
}
