package it.milanpartite.next

import android.Manifest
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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val Red=Color(0xFFE63349)
private val Bg=Color(0xFF101015)
private val Panel=Color(0xFF202029)
private val Muted=Color(0xFFB4B5C0)
private val Green=Color(0xFF88D6A0)
fun formatDate(time:Long)=if(time<=0)"Data da definire" else Instant.ofEpochMilli(time).atZone(ZoneId.of("Europe/Rome")).format(DateTimeFormatter.ofPattern("EEE d MMM · HH:mm",Locale.ITALIAN))
private fun localStatus(m:Match)=when{m.live->m.minute?.let{"$it' · "+if(m.status=="HT")"Intervallo" else "Live"}?:"Diretta";m.finished->"Finale";m.scheduled->formatDate(m.kickoff);m.status=="PST"->"Rinviata";m.status=="CANC"->"Annullata";else->m.status}

class MainActivity:ComponentActivity(){
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState);enableEdgeToEdge()
        Notifications.channels(this);SyncWorker.schedule(this)
        setContent{
            MaterialTheme(colorScheme=darkColorScheme(primary=Red,onPrimary=Color.White,background=Bg,surface=Panel,onSurface=Color.White,onSurfaceVariant=Muted,secondary=Color(0xFFF2A5AE))){
                MilanApp(this)
            }
        }
    }
}

@Composable
private fun MilanApp(activity:MainActivity){
    val store=remember{Store(activity)}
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
    fun refresh(force:Boolean=false){
        if(busy)return
        scope.launch{
            busy=true
            try{snap=Repository.refresh(activity,force=force);if(snap.note.isNotBlank())message=snap.note}
            finally{busy=false}
        }
    }
    fun spoiler(v:Boolean){
        noSpoiler=v;store.noSpoiler=v;revealed=false
        MatchWidget.refresh(activity)
        if(v){activity.getSystemService(android.app.NotificationManager::class.java).cancelAll()
            activity.stopService(Intent(activity,MatchPollService::class.java))}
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
        while(isActive){delay(10000);if(!busy){val cached=store.snapshot;if(cached.updated>snap.updated)snap=cached}}
    }
    LaunchedEffect(message){if(message.isNotBlank()){snackbar.showSnackbar(message);message=""}}
    Scaffold(containerColor=Bg,snackbarHost={SnackbarHost(snackbar)},topBar={
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal=18.dp,vertical=14.dp),verticalAlignment=Alignment.CenterVertically){
            if(selected!=null)TextButton(onClick={selected=null;revealed=false}){Text("‹ Indietro")}
            else Box(Modifier.size(42.dp).background(Red,RoundedCornerShape(14.dp)),contentAlignment=Alignment.Center){Text("M",fontWeight=FontWeight.Black,fontSize=24.sp)}
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)){Text(if(selected==null)"Milan Partite" else "Dettaglio partita",fontSize=22.sp,fontWeight=FontWeight.Bold);Text("v${BuildConfig.VERSION_NAME}",color=Muted,fontSize=11.sp)}
            if(selected==null)TextButton(onClick={refresh(true)},enabled=!busy){Text(if(busy)"…" else "Aggiorna")}
        }
    },bottomBar={
        if(selected==null)NavigationBar(containerColor=Panel){
            listOf("Home" to "⌂","Partite" to "▦","Classifica" to "≡","Avvisi" to "◉","Altro" to "⚙").forEach{(label,icon)->
                NavigationBarItem(selected=tab==label,onClick={tab=label;revealed=false},icon={Text(icon,fontSize=23.sp)},label={Text(label,fontSize=10.sp)},colors=NavigationBarItemDefaults.colors(selectedIconColor=Color.White,indicatorColor=Red))
            }
        }
    }){pad->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal=16.dp).padding(bottom=18.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
            val chosen=selected
            if(chosen!=null){
                DetailView(activity,chosen,noSpoiler&&!revealed,onReveal={revealed=true},onCalendar={calendar(chosen)})
            }else when(tab){
                "Home"->{
                    if(noSpoiler)Row(verticalAlignment=Alignment.CenterVertically){Text("No Spoiler attivo",color=Red,modifier=Modifier.weight(1f));TextButton(onClick={revealed=!revealed}){Text(if(revealed)"Nascondi" else "Mostra risultati")}}
                    val main=snap.active?:snap.next?:snap.recent
                    if(main!=null){
                        MatchCard(main,noSpoiler&&!revealed,onOpen={selected=main;revealed=false},hero=true)
                        if(main.scheduled&&main.kickoff>0)Button(onClick={calendar(main)},modifier=Modifier.fillMaxWidth()){Text("Aggiungi al calendario")}
                    } else Section("Prima configurazione"){Text("LiveScore MCP carica il calendario senza chiave. Configura API-Football solo per migliorare la diretta.",color=Muted);Button(onClick={tab="Altro"}){Text("Configura fonti")}}
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        Button(onClick={monitor()},modifier=Modifier.weight(1f),enabled=snap.active!=null||(snap.next?.kickoff?:Long.MAX_VALUE)<=System.currentTimeMillis()+30*60000){Text("Segui live")}
                        OutlinedButton(onClick={activity.stopService(Intent(activity,MatchPollService::class.java));message="Monitoraggio terminato"},modifier=Modifier.weight(1f)){Text("Ferma")}
                    }
                    Section("Stato dati"){
                        Text(if(snap.source.isBlank())"Nessuna fonte configurata" else snap.source,color=if(snap.stale)Muted else Green,fontWeight=FontWeight.SemiBold)
                        Text("Ultimo dato: "+if(snap.updated>0)formatDate(snap.updated) else "—",color=Muted)
                        Text("Quota API-Football: ${store.remaining?.let{"$it richieste"}?:"non nota"}",color=Muted)
                        if(snap.stale)Text(snap.note.ifBlank{"Dati non aggiornati"},color=Red)
                    }
                    snap.next?.takeIf{it!=main}?.let{Text("Prossima partita",fontWeight=FontWeight.Bold,fontSize=19.sp);MatchCard(it,noSpoiler&&!revealed,{selected=it});OutlinedButton(onClick={calendar(it)},modifier=Modifier.fillMaxWidth()){Text("Aggiungi al calendario")}}
                    Text("Ultimi risultati",fontSize=19.sp,fontWeight=FontWeight.Bold)
                    snap.matches.filter{it.finished}.sortedByDescending{it.kickoff}.take(4).forEach{m->MatchCard(m,noSpoiler&&!revealed,{selected=m;revealed=false})}
                }
                "Partite"->{
                    var filter by remember{mutableStateOf("Tutte")}
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){listOf("Tutte","Prossime","Giocate").forEach{f->FilterChip(selected=filter==f,onClick={filter=f},label={Text(f)})}}
                    if(noSpoiler)TextButton(onClick={revealed=!revealed}){Text(if(revealed)"Nascondi" else "Mostra risultati")}
                    val rows=when(filter){"Prossime"->snap.matches.filter{it.scheduled||it.live}.sortedBy{it.kickoff};"Giocate"->snap.matches.filter{it.finished}.sortedByDescending{it.kickoff};else->snap.matches.sortedByDescending{it.kickoff}}
                    if(rows.isEmpty())Text("Nessuna partita disponibile.",color=Muted)
                    rows.forEach{m->MatchCard(m,noSpoiler&&!revealed,{selected=m;revealed=false})}
                }
                "Classifica"->{
                    if(noSpoiler&&!revealed){Section("Classifica nascosta"){Text("La classifica può anticipare l'esito della partita.");Button(onClick={revealed=true}){Text("Mostra classifica")}}}
                    else TableView(activity)
                }
                "Avvisi"->{
                    Section("Notifiche"){
                        Toggle("No Spoiler",noSpoiler,onChange={spoiler(it)})
                        var goals by remember{mutableStateOf(store.goalEnabled)}
                        Toggle("Gol e fine partita",goals){goals=it;store.goalEnabled=it}
                        Button(onClick={if(Build.VERSION.SDK_INT>=33)permission.launch(Manifest.permission.POST_NOTIFICATIONS) else message="Notifiche disponibili"}){Text("Permessi notifiche")}
                        Text("Live Updates: Android può promuovere la notifica durante il monitoraggio. Non è garantita la visualizzazione sullo smartwatch.",color=Muted,fontSize=13.sp)
                    }
                    Section("Promemoria"){
                        var enabled by remember{mutableStateOf(store.reminderEnabled)}
                        var mins by remember{mutableIntStateOf(store.reminder)}
                        Toggle("Ricorda il calcio d'inizio",enabled){enabled=it;store.reminderEnabled=it;Reminder.schedule(activity,snap.next)}
                        Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){listOf(15,30,60,120).forEach{v->FilterChip(selected=mins==v,onClick={mins=v;store.reminder=v;Reminder.schedule(activity,snap.next)},label={Text(if(v<60)"${v}m" else "${v/60}h")})}}
                        if(Build.VERSION.SDK_INT>=31&&!activity.getSystemService(android.app.AlarmManager::class.java).canScheduleExactAlarms())OutlinedButton(onClick={runCatching{activity.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:${activity.packageName}")))}.onFailure{message="Impostazione non disponibile"}}){Text("Abilita promemoria precisi")}
                    }
                    TelegramSettings(store){message=it}
                }
                else->SettingsView(activity,store,onSaved={refresh(true)},onRestored={noSpoiler=store.noSpoiler;revealed=false;MatchWidget.refresh(activity);Reminder.schedule(activity,snap.next)},notify={message=it})
            }
        }
    }
}

@Composable private fun Section(title:String,content:@Composable ColumnScope.()->Unit){
    Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(20.dp),modifier=Modifier.fillMaxWidth()){
        Column(Modifier.padding(17.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){Text(title,fontSize=19.sp,fontWeight=FontWeight.Bold);content()}
    }
}
@Composable private fun MatchCard(m:Match,hidden:Boolean,onOpen:()->Unit,hero:Boolean=false){
    Card(onClick=onOpen,modifier=Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(20.dp)){
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){Text(m.competition,color=Muted,fontSize=12.sp,modifier=Modifier.weight(1f));Text(if(hidden)formatDate(m.kickoff) else localStatus(m),color=if(m.live&&!hidden)Red else Muted,fontSize=12.sp)}
            Row(verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){Text(m.home,fontSize=if(hero)20.sp else 17.sp,fontWeight=FontWeight.Bold);Text(m.away,fontSize=if(hero)20.sp else 17.sp,fontWeight=FontWeight.Bold)}
                if(!m.scheduled||hidden)Text(if(hidden)"•• – ••" else m.score,fontSize=if(hero)32.sp else 23.sp,fontWeight=FontWeight.Black)
                else Text("›",fontSize=28.sp,color=Muted)
            }
            if(m.tv.isNotBlank())Text("TV · ${m.tv}",color=Muted)
            if(hero)Text("Dettaglio partita  ›",color=Red,fontWeight=FontWeight.SemiBold,fontSize=14.sp)
        }
    }
}
@Composable private fun Toggle(label:String,checked:Boolean,onChange:(Boolean)->Unit){
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text(label,Modifier.weight(1f));Switch(checked,onChange)}
}
@Composable private fun DetailView(c:MainActivity,m:Match,hidden:Boolean,onReveal:()->Unit,onCalendar:()->Unit){
    MatchCard(m,hidden,{},true)
    if(hidden){Button(onClick=onReveal){Text("Mostra risultato e dettagli")};return}
    if(m.scheduled)OutlinedButton(onClick=onCalendar){Text("Aggiungi al calendario")}
    var detail by remember(m.id,m.source){mutableStateOf(MatchDetail())}
    var error by remember(m.id,m.source){mutableStateOf("")}
    var loading by remember(m.id,m.source){mutableStateOf(true)}
    var page by remember{mutableIntStateOf(0)}
    LaunchedEffect(m.id,m.source){
        try{detail=Repository.detail(c,m)}catch(e:Exception){if(e is CancellationException)throw e;error=if(e is ApiFailure)e.message.orEmpty() else "Dettagli non disponibili"}finally{loading=false}
    }
    TabRow(selectedTabIndex=page){listOf("Cronaca","Statistiche","Formazioni").forEachIndexed{i,t->Tab(selected=page==i,onClick={page=i},text={Text(t,fontSize=12.sp)})}}
    if(loading)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(error.isNotBlank())Text(error,color=Red)
    if(!loading) when(page){
        0->Section("Cronaca"){if(detail.events.isEmpty())Text("Cronaca non disponibile dalla fonte.",color=Muted);detail.events.asReversed().forEach{e->Row(verticalAlignment=Alignment.Top){Text("${e.minute}'",color=Red,modifier=Modifier.width(40.dp));Column{Text(listOf(e.type,e.player).filter{it.isNotBlank()}.joinToString(" · "),fontWeight=FontWeight.SemiBold);Text(listOf(e.team,e.detail).filter{it.isNotBlank()}.joinToString(" · "),color=Muted)}};HorizontalDivider()}}
        1->Section("Statistiche"){if(detail.stats.isEmpty())Text("Statistiche non disponibili.",color=Muted);detail.stats.forEach{st->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(st.home,fontWeight=FontWeight.Bold);Text(st.label,color=Muted,fontSize=13.sp);Text(st.away,fontWeight=FontWeight.Bold)};val a=st.home.removeSuffix("%").toFloatOrNull();val b=st.away.removeSuffix("%").toFloatOrNull();if(a!=null&&b!=null&&a+b>0){LinearProgressIndicator(progress={a/(a+b)},modifier=Modifier.fillMaxWidth(),color=Red,trackColor=Color(0xFF756631))}}}
        else->{if(detail.lineups.isEmpty())Section("Formazioni"){Text("Formazioni non ancora disponibili.",color=Muted)};detail.lineups.forEach{l->Section(l.team+" · "+l.formation){Text("Titolari",fontWeight=FontWeight.Bold);Pitch(l);l.starters.forEach{Text(it)};if(l.substitutes.isNotEmpty()){HorizontalDivider();Text("Panchina",fontWeight=FontWeight.Bold);l.substitutes.forEach{Text(it,color=Muted)}}}}}
    }
}
@Composable private fun Pitch(l:TeamLineup){
    val rows=l.positioned.mapNotNull{p->p.grid.substringBefore(":").toIntOrNull()?.let{it to p}}.groupBy({it.first},{it.second})
    if(rows.isEmpty())return
    Column(Modifier.fillMaxWidth().background(Color(0xFF17432E),RoundedCornerShape(14.dp)).padding(8.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
        rows.toSortedMap(compareByDescending{it}).values.forEach{players->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){
                players.sortedBy{it.grid.substringAfter(":").toIntOrNull()?:0}.forEach{p->
                    Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally){
                        Box(Modifier.size(29.dp).background(Red,RoundedCornerShape(20.dp)),contentAlignment=Alignment.Center){Text(p.number?.toString()?:"–",fontSize=12.sp,fontWeight=FontWeight.Bold)}
                        Text(p.name.substringAfterLast(" "),fontSize=10.sp,maxLines=2)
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
        if(error.isNotBlank())Text(error,color=Red)
        if(rows.isEmpty()&&!loading)Text("Serve una fonte con classifica disponibile.",color=Muted)
        if(rows.isNotEmpty()){Row{Text("#",Modifier.width(30.dp),color=Muted);Text("Squadra",Modifier.weight(1f),color=Muted);Text("G",Modifier.width(35.dp),color=Muted);Text("DR",Modifier.width(36.dp),color=Muted);Text("Pt",Modifier.width(32.dp),color=Muted)}
            rows.forEach{r->Row(Modifier.fillMaxWidth().background(if(sameTeam(r.team,"Milan"))Red.copy(alpha=.17f) else Color.Transparent).padding(vertical=7.dp)){Text("${r.rank}",Modifier.width(30.dp));Text(r.team,Modifier.weight(1f));Text("${r.played}",Modifier.width(35.dp));Text("${r.difference}",Modifier.width(36.dp));Text("${r.points}",Modifier.width(32.dp),fontWeight=FontWeight.Bold)}}}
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
@Composable private fun SettingsView(c:MainActivity,s:Store,onSaved:()->Unit,onRestored:()->Unit,notify:(String)->Unit){
    var api by remember{mutableStateOf(s.secret("football"))};var secondary by remember{mutableStateOf(s.secret("secondary"))};var feed by remember{mutableStateOf(s.feed)}
    val scope=rememberCoroutineScope()
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")){uri->if(uri!=null)runCatching{c.contentResolver.openOutputStream(uri)!!.use{it.write(s.backup().toString(2).toByteArray())}}.onSuccess{notify("Backup salvato senza segreti")}.onFailure{notify("Backup non riuscito")}}
    val restore=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null)runCatching{val content=c.contentResolver.openInputStream(uri)!!.use{val b=ByteArray(65537);val out=java.io.ByteArrayOutputStream();while(out.size()<b.size){val n=it.read(b,0,minOf(8192,b.size-out.size()));if(n<0)break;out.write(b,0,n)};require(out.size()<=65536);out.toByteArray()};s.restore(JSONObject(content.toString(Charsets.UTF_8)));onRestored()}.onSuccess{notify("Preferenze ripristinate")}.onFailure{notify("File di backup non valido")}}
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
    Section("Aggiornamenti"){
        Text("Versione ${BuildConfig.VERSION_NAME}")
        Button(onClick={scope.launch{
            try{
                    val r=withContext(Dispatchers.IO){Http.json("https://api.github.com/repos/chrisquire80/milan-partite/releases/latest").json}
                    val tag=r.optString("tag_name")
                    if(tag.startsWith("android-v2.") && tag.removePrefix("android-v").split(".").mapNotNull{it.toIntOrNull()}.let{v->v.size==3 && v.fold(0L){n,i->n*1000+i}>2_000_000L} &&r.optJSONArray("assets")?.objects().orEmpty().any{it.optString("name").startsWith("milan-partite-2.")&&it.optString("name").endsWith(".apk")}){
                        c.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/chrisquire80/milan-partite/releases/tag/$tag")))
                    }else notify("Nessun aggiornamento stabile 2.x disponibile")
            }catch(e:Exception){if(e is CancellationException)throw e;notify("Controllo aggiornamento non riuscito")}
        }},modifier=Modifier.fillMaxWidth()){Text("Controlla aggiornamenti")}
        Text("Le release 1.x non sono compatibili con questa installazione. L'installazione richiede la tua conferma.",color=Muted,fontSize=13.sp)
    }
    Section("Backup impostazioni"){
        Text("Esportazione delle preferenze. Chiavi API, bot, chat ID e credenziali non vengono esportati.",color=Muted)
        OutlinedButton(onClick={export.launch("milan-partite-preferenze.json")},modifier=Modifier.fillMaxWidth()){Text("Esporta")}
        OutlinedButton(onClick={restore.launch(arrayOf("application/json","text/plain"))},modifier=Modifier.fillMaxWidth()){Text("Importa")}
    }
}
