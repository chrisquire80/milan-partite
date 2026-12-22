package it.milanpartite.next

/** Una verifica mai effettuata o fallita non equivale a una versione aggiornata. */
internal enum class UpdateStatusKind{UNKNOWN,BUSY,AVAILABLE,CURRENT,ERROR}
internal data class UpdateDisplay(val kind:UpdateStatusKind,val text:String)
internal fun updateDisplay(availableVersion:String?,lastSuccessfulCheck:Long,error:String?,busyText:String?):UpdateDisplay=when{
    !busyText.isNullOrBlank()->UpdateDisplay(UpdateStatusKind.BUSY,busyText)
    !error.isNullOrBlank()->UpdateDisplay(UpdateStatusKind.ERROR,error)
    !availableVersion.isNullOrBlank()->UpdateDisplay(UpdateStatusKind.AVAILABLE,"Nuova versione $availableVersion disponibile")
    lastSuccessfulCheck>0->UpdateDisplay(UpdateStatusKind.CURRENT,"Sei già all’ultima versione")
    else->UpdateDisplay(UpdateStatusKind.UNKNOWN,"Controlla se è disponibile un aggiornamento")
}

internal data class ChangelogEntry(val version:String,val date:String,val items:List<String>)
internal val milanChangelog=listOf(
    ChangelogEntry("2.0.19","22/12/2026",listOf(
        "Cronaca, statistiche e formazioni mostrano uno stato distinto dei dati, con controlli adattati a schermi piccoli e caratteri grandi.",
        "Transizioni leggere alla scelta della sezione e accento soltanto su dati effettivamente cambiati e ricevuti dalla stessa fonte. No spoiler e animazioni di sistema rispettati."
    )),
    ChangelogEntry("2.0.18","19/12/2026",listOf(
        "Contrasto migliorato per testi, pulsanti e stati rossi.",
        "Interruttori e risultati più chiari per i lettori di schermo; punteggio adattato agli schermi piccoli e ai caratteri grandi."
    )),
    ChangelogEntry("2.0.15","18/12/2026",listOf(
        "Modalità Match Day e avvisi intelligenti con protezione No spoiler.",
        "Centro partita rinnovato con cronaca, statistiche e formazioni quando disponibili."
    )),
    ChangelogEntry("2.0.14","18/12/2026",listOf(
        "Schermata aggiornamento e changelog coordinati con le altre app.",
        "Widget compatto ed esteso con la stessa identità visiva, e avvisi con marchio Milan Partite."
    )),
    ChangelogEntry("2.0.13","18/12/2026",listOf(
        "Invii Telegram più affidabili tramite coda persistente e tentativi limitati.",
        "Il widget distingue la diretta aggiornata dall’ultimo dato noto."
    )),
    ChangelogEntry("2.0.12","17/12/2026",listOf(
        "Il Diavolo rossonero è ora presente anche in app, widget e notifiche."
    )),
    ChangelogEntry("2.0.11","17/12/2026",listOf(
        "Nuova icona launcher: Diavolo rosso su fondo nero."
    )),
    ChangelogEntry("2.0.9","17/12/2026",listOf(
        "Widget compatto ed esteso con stemmi, conto alla rovescia e stato della partita."
    ))
)
