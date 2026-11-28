package com.kale.browser

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Misafir modu: acikken gecmis, yer imleri ve indirme listesi gizlenir, gecmis kaydedilmez. */
object Guest {
    var on by mutableStateOf(false)
}
