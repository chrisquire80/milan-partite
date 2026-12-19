package it.milanpartite.next

import androidx.compose.ui.graphics.Color

// Brand red is still used for decoration. The readable foreground red maintains
// AA contrast over both dark panels and semi-transparent red status pills.
internal val MilanBrandRed=Color(0xFFEE3346)
internal val MilanReadableRed=Color(0xFFFF707E)
internal val MilanDarkBackground=Color(0xFF0D0E11)
internal val MilanPanel=Color(0xFF181A20)

internal fun stackHeroScore(contentWidthDp:Float,fontScale:Float):Boolean =
    contentWidthDp < 310f || fontScale >= 1.3f

internal fun resultName(label:String)=when(label){
    "V"->"Vittoria"
    "N"->"Pareggio"
    "P"->"Sconfitta"
    else->label
}

/** Use the same privacy flag as the visible score. Never expose a hidden number
 * in accessibility semantics, even when the match has current provider data. */
internal fun matchScoreName(match:Match,concealed:Boolean,allowPartial:Boolean=false):String=when{
    concealed->"Risultato nascosto"
    (match.homeGoals==null && match.awayGoals==null)||(!allowPartial&&(match.homeGoals==null||match.awayGoals==null))->"Risultato non disponibile"
    else->"${match.home}: ${match.homeGoals?.toString()?:"non disponibile"}; ${match.away}: ${match.awayGoals?.toString()?:"non disponibile"}"
}
