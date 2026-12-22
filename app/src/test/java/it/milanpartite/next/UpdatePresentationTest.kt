package it.milanpartite.next

import org.junit.Assert.*
import org.junit.Test

class UpdatePresentationTest{
    @Test fun noFalsePositiveCurrentVersion(){
        assertEquals(UpdateStatusKind.UNKNOWN,updateDisplay(null,0,null,null).kind)
        assertEquals(UpdateStatusKind.ERROR,updateDisplay(null,123,"Controllo non riuscito",null).kind)
        assertEquals("Sei già all’ultima versione",updateDisplay(null,123,null,null).text)
    }
    @Test fun availableAndBusyAndErrors(){
        val available=updateDisplay("2.0.15",123,null,null)
        assertEquals(UpdateStatusKind.AVAILABLE,available.kind)
        assertEquals("Nuova versione 2.0.15 disponibile",available.text)
        assertEquals(UpdateStatusKind.BUSY,updateDisplay("2.0.15",123,null,"Controllo aggiornamenti…").kind)
        assertEquals(UpdateStatusKind.ERROR,updateDisplay("2.0.15",123,"Connessione assente",null).kind)
    }
    @Test fun changelogNewestFirstAndPresent(){
        assertEquals(listOf("2.0.19","2.0.18","2.0.15","2.0.14","2.0.13","2.0.12","2.0.11","2.0.9"),milanChangelog.map{it.version})
        assertTrue(milanChangelog.all{it.date.matches(Regex("[0-9]{2}/[0-9]{2}/[0-9]{4}"))&&it.items.isNotEmpty()})
    }
}
