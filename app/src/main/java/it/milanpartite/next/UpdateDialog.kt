package it.milanpartite.next

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** A single dialog for automatic discovery, Home, and manual Settings entry. The scroll area
 * includes every action so large fonts/small displays never hide install or dismissal. */
@Composable internal fun MilanUpdateDialog(
    update:AppUpdate,transfer:UpdateTransfer,confirmed:Boolean,otherTransferBusy:Boolean,checking:Boolean,checkError:String?,
    onDownload:()->Unit,onInstall:()->Unit,onCancel:()->Unit,onRecheck:()->Unit,onSkip:()->Unit,onLater:()->Unit
){
    val red=MilanReadableRed;val panel=MilanPanel;val fg=Color(0xFFF4F4F6);val muted=Color(0xFFB7BBC5)
    val busy=transfer.stage==UpdateTransferStage.INSTALLING||transfer.stage==UpdateTransferStage.HANDOFF
    Dialog(onDismissRequest={if(!busy)onLater()},properties=DialogProperties(dismissOnBackPress=!busy,dismissOnClickOutside=false,usePlatformDefaultWidth=false)){
        Surface(modifier=Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=24.dp).widthIn(max=480.dp),
            shape=RoundedCornerShape(28.dp),color=Color(0xFF202229),border=BorderStroke(1.dp,Color(0xFF393B43))){
            Column(Modifier.verticalScroll(rememberScrollState()).padding(22.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    Image(painterResource(R.drawable.ic_diavolo_app),contentDescription=null,modifier=Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)))
                    Column(Modifier.weight(1f)){
                        Text("AGGIORNAMENTO APP",color=red,fontSize=11.sp,fontWeight=FontWeight.Bold)
                        Text("Milan Partite",color=fg,fontWeight=FontWeight.Bold,fontSize=16.sp)
                    }
                }
                Text(if(confirmed)"Una nuova versione è disponibile." else "Aggiornamento da verificare.",color=fg,fontWeight=FontWeight.Bold,fontSize=27.sp,lineHeight=32.sp,modifier=Modifier.semantics{heading()})
                Surface(shape=RoundedCornerShape(16.dp),color=panel,border=BorderStroke(1.dp,Color(0xFF393B43))){
                    BoxWithConstraints(Modifier.fillMaxWidth().padding(13.dp)){
                        val stacked=maxWidth<260.dp||LocalDensity.current.fontScale>1.15f
                        if(stacked)Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                            UpdateVersionLabel("INSTALLATA",BuildConfig.VERSION_NAME,muted,fg)
                            HorizontalDivider(color=Color(0xFF393B43))
                            UpdateVersionLabel("NUOVA VERSIONE",update.displayVersion,red,red)
                        }else Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                            Column(Modifier.weight(1f)){UpdateVersionLabel("INSTALLATA",BuildConfig.VERSION_NAME,muted,fg)}
                            Text("→",color=muted,fontSize=18.sp)
                            Column(Modifier.weight(1f)){UpdateVersionLabel("NUOVA VERSIONE",update.displayVersion,red,red)}
                        }
                    }
                }
                Text("Cosa c’è di nuovo",color=fg,fontSize=20.sp,fontWeight=FontWeight.Bold,modifier=Modifier.semantics{heading()})
                // Release text is bounded by the catalog and rendered as plain text, never HTML/links.
                Column(Modifier.heightIn(max=170.dp).verticalScroll(rememberScrollState())){Text(update.notes.ifBlank{"Note di rilascio non disponibili."},fontSize=14.sp,color=muted,lineHeight=20.sp)}
                HorizontalDivider(color=Color(0xFF393B43))
                if(checking)Text("Controllo aggiornamenti…",color=muted,fontSize=13.sp,modifier=Modifier.semantics{liveRegion=LiveRegionMode.Polite})
                else if(!checkError.isNullOrBlank())Text(checkError,color=Color(0xFFF0B56D),fontSize=13.sp,modifier=Modifier.semantics{liveRegion=LiveRegionMode.Polite})
                when(transfer.stage){
                    UpdateTransferStage.DOWNLOADING->{
                        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                            Text("Scaricamento in corso · ${transfer.progress}%",color=fg,fontWeight=FontWeight.Bold,modifier=Modifier.semantics{liveRegion=LiveRegionMode.Polite})
                            LinearProgressIndicator(progress={transfer.progress/100f},modifier=Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),color=red,trackColor=panel)
                            Text("Verifica di sicurezza prima dell’installazione.",fontSize=13.sp,color=muted)
                        }
                        Button(onClick={},enabled=false,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("Installa aggiornamento")}
                        OutlinedButton(onClick=onCancel,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("Annulla download",color=red)}
                    }
                    UpdateTransferStage.READY->{
                        Text("Download completato",color=fg,fontWeight=FontWeight.Bold,modifier=Modifier.semantics{liveRegion=LiveRegionMode.Polite})
                        Text("Firma, checksum SHA-256, pacchetto e versione verificati. Verranno ricontrollati prima dell’installazione.",color=muted,fontSize=13.sp)
                        if(confirmed)Button(onClick=onInstall,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp),shape=RoundedCornerShape(15.dp)){Text("Installa aggiornamento",fontWeight=FontWeight.Bold)}
                        else OutlinedButton(onClick=onRecheck,enabled=!checking,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("Controlla di nuovo prima di installare")}
                    }
                    UpdateTransferStage.INSTALLING->{
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                            CircularProgressIndicator(Modifier.size(20.dp),color=red,strokeWidth=2.dp)
                            Text("Ultima verifica dell’APK…",color=fg,modifier=Modifier.semantics{liveRegion=LiveRegionMode.Polite})
                        }
                        Button(onClick={},enabled=false,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("Installa aggiornamento")}
                    }
                    UpdateTransferStage.HANDOFF->{
                        Text("Installazione aperta in Android",color=fg,fontWeight=FontWeight.Bold,modifier=Modifier.semantics{liveRegion=LiveRegionMode.Polite})
                        Text("Attendi il ritorno dalla finestra di installazione.",color=muted,fontSize=13.sp)
                        Button(onClick={},enabled=false,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("Installa aggiornamento")}
                    }
                    UpdateTransferStage.ERROR,UpdateTransferStage.IDLE->{
                        if(transfer.stage==UpdateTransferStage.ERROR)Text(transfer.error,color=Color(0xFFF0B56D),fontSize=14.sp,modifier=Modifier.semantics{liveRegion=LiveRegionMode.Polite})
                        else Text(if(otherTransferBusy)"Un altro download è in corso" else if(confirmed)"Pronto per il download" else "Disponibilità da verificare",color=fg,fontWeight=FontWeight.Bold)
                        if(confirmed)Button(onClick=onDownload,enabled=!otherTransferBusy,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp),shape=RoundedCornerShape(15.dp)){
                            Text(if(transfer.stage==UpdateTransferStage.ERROR)"Riprova download" else "Scarica aggiornamento",fontWeight=FontWeight.Bold)
                        }else OutlinedButton(onClick=onRecheck,enabled=!checking,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("Controlla aggiornamenti")}
                        Text("Firma e SHA-256 verificati prima di installare.",color=muted,fontSize=12.sp)
                    }
                }
                Text("I tuoi dati restano nell’app. Android chiederà conferma.",color=muted,fontSize=13.sp)
                HorizontalDivider(color=Color(0xFF393B43))
                Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    TextButton(onClick=onSkip,enabled=!busy,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("Salta questa versione",color=fg)}
                    TextButton(onClick=onLater,enabled=!busy,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("Più tardi",color=red,fontWeight=FontWeight.Bold)}
                }
            }
        }
    }
}

@Composable private fun UpdateVersionLabel(label:String,version:String,labelColor:Color,versionColor:Color){
    Text(label,color=labelColor,fontSize=11.sp,fontWeight=FontWeight.Bold)
    Text(version,color=versionColor,fontSize=19.sp,fontWeight=FontWeight.Bold)
}
