package it.milanpartite.next

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test

class MilanAccessibilityTest {
    private fun contrast(a:Color,b:Color):Float{
        val x=a.luminance();val y=b.luminance()
        return (maxOf(x,y)+.05f)/(minOf(x,y)+.05f)
    }

    @Test fun smallLabelAndButtonContrast(){
        assertTrue("white on original brand red is below AA for small text",contrast(Color.White,MilanBrandRed)<4.5f)
        assertTrue(contrast(MilanDarkBackground,MilanReadableRed)>=4.5f)
        assertTrue(contrast(MilanReadableRed,MilanPanel)>=4.5f)
        assertTrue(contrast(MilanReadableRed,MilanBrandRed.copy(alpha=.16f).compositeOver(MilanPanel))>=4.5f)
        assertTrue(contrast(MilanReadableRed,MilanBrandRed.copy(alpha=.12f).compositeOver(Color(0xFF28151E)))>=4.5f)
        assertTrue(contrast(MilanDarkBackground,MilanBrandRed)>=4.5f)
    }

    @Test fun narrowOrLargeTextLayoutStacksScore(){
        assertTrue(stackHeroScore(258f,1f))
        assertTrue(stackHeroScore(328f,2f))
        assertFalse(stackHeroScore(328f,1f))
    }

    @Test fun scoreDescriptionIncludesTeamsButNeverSpoils(){
        val m=Match("id","Serie A",0,"Milan","Como",2,1,"1H",33)
        assertEquals("Milan: 2; Como: 1",matchScoreName(m,false))
        assertEquals("Risultato nascosto",matchScoreName(m,true))
        assertEquals("Risultato non disponibile",matchScoreName(m.copy(homeGoals=null,awayGoals=null),false))
        assertEquals("Risultato non disponibile",matchScoreName(m.copy(homeGoals=null),false))
        assertEquals("Milan: non disponibile; Como: 1",matchScoreName(m.copy(homeGoals=null),false,allowPartial=true))
        assertEquals("Risultato nascosto",matchScoreName(m.copy(homeGoals=null),true,allowPartial=true))
        assertEquals("Vittoria",resultName("V"))
        assertEquals("Pareggio",resultName("N"))
        assertEquals("Sconfitta",resultName("P"))
        assertEquals("Ultimo dato noto",resultName("Ultimo dato noto"))
    }
}
