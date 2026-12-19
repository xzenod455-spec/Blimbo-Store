package com.blimbo.store

import com.google.firebase.firestore.DocumentSnapshot
import java.util.Locale

data class AppItem(
    val id: String, val name: String, val developerUid: String, val developerName: String,
    val description: String, val category: String, val iconUrl: String, val version: String,
    val price: Long, val status: String, val note: String, val downloads: Long, val createdAt: Long,
    val sizeBytes: Long = 0L, val updatedAt: Long = 0L, val whatsNew: String = ""
)

data class Ad(val id: String, val imageUrl: String, val linkUrl: String, val durationSec: Long,
              val expiresAt: Long, val active: Boolean, val order: Long, val videoUrl: String = "", val videoParts: Long = 0L)

data class PayMethod(val id: String, val name: String, val instructions: String, val enabled: Boolean)

data class Order(
    val id: String, val userUid: String, val userName: String, val appId: String, val appName: String,
    val developerUid: String, val price: Long, val method: String, val reference: String,
    val status: String, val devAmount: Long, val commission: Long, val createdAt: Long
)

data class Withdrawal(
    val id: String, val userUid: String, val userName: String, val kind: String, val amount: Long,
    val cardNumber: String, val cardHolder: String, val status: String, val createdAt: Long
)

data class PubCfg(val commission: Double = 10.0, val currency: String = "IQD", val supportUrl: String = "")

fun DocumentSnapshot.toApp() = AppItem(
    id, getString("name") ?: "", getString("developerUid") ?: "", getString("developerName") ?: "",
    getString("description") ?: "", getString("category") ?: "", getString("iconUrl") ?: "",
    getString("version") ?: "", getLong("price") ?: 0L, getString("status") ?: "pending",
    getString("note") ?: "", getLong("downloads") ?: 0L, getLong("createdAt") ?: 0L,
    getLong("sizeBytes") ?: 0L, getLong("updatedAt") ?: 0L, getString("whatsNew") ?: ""
)

fun DocumentSnapshot.toAd() = Ad(
    id, getString("imageUrl") ?: "", getString("linkUrl") ?: "", getLong("durationSec") ?: 5L,
    getLong("expiresAt") ?: 0L, getBoolean("active") ?: true, getLong("order") ?: 0L,
    getString("videoUrl") ?: "", getLong("videoParts") ?: 0L
)

fun DocumentSnapshot.toPay() = PayMethod(
    id, getString("name") ?: "", getString("instructions") ?: "", getBoolean("enabled") ?: true
)

fun DocumentSnapshot.toOrder() = Order(
    id, getString("userUid") ?: "", getString("userName") ?: "", getString("appId") ?: "",
    getString("appName") ?: "", getString("developerUid") ?: "", getLong("price") ?: 0L,
    getString("method") ?: "", getString("reference") ?: "", getString("status") ?: "pending",
    getLong("devAmount") ?: 0L, getLong("commission") ?: 0L, getLong("createdAt") ?: 0L
)

fun DocumentSnapshot.toWd() = Withdrawal(
    id, getString("userUid") ?: "", getString("userName") ?: "", getString("kind") ?: "dev",
    getLong("amount") ?: 0L, getString("cardNumber") ?: "", getString("cardHolder") ?: "",
    getString("status") ?: "pending", getLong("createdAt") ?: 0L
)

fun Long.money(cur: String): String = String.format(Locale.US, "%,d %s", this, cur)

fun maskCard(s: String): String = "•••• " + s.takeLast(4)

fun statusAr(s: String): String = when (s) {
    "pending" -> "قيد المراجعة"
    "approved" -> "مقبول"
    "rejected" -> "مرفوض"
    "changes" -> "يحتاج تعديل"
    "confirmed" -> "مؤكد"
    "done" -> "تم التحويل"
    else -> s
}

val categories = listOf("ألعاب", "تطبيقات", "أدوات", "تواصل", "تعليم", "ترفيه", "أخرى")
