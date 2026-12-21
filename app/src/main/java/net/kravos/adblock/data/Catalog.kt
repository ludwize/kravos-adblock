package net.kravos.adblock.data

data class ListDef(
    val id: String,
    val name: String,
    val desc: String,
    val url: String,
    val defaultOn: Boolean = false,
)

/** Curated DNS blocklists (all free). URLs are verified by the probe workflow on every change of .github/probe. */
object Catalog {
    private const val HAGEZI = "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/"

    val builtin = listOf(
        ListDef("adguard", "AdGuard DNS filter", "Reklame i trackeri; osnova, najmanje lažnih blokada", "https://adguardteam.github.io/AdGuardSDNSFilter/Filters/filter.txt", true),
        ListDef("hagezi_pro", "HaGeZi Pro", "Reklame, trackeri, malver; ravnoteža blokiranja i kompatibilnosti", HAGEZI + "pro.txt", true),
        ListDef("hagezi_tif", "HaGeZi Pretnje (velika, ~18 MB)", "Malver, phishing, prevare; ~880 000 domena, više RAM-a i prvo preuzimanje", HAGEZI + "tif.txt", false),
        ListDef("hagezi_popup", "HaGeZi Pop-up reklame", "Agresivne pop-up i redirect reklame", HAGEZI + "popupads.txt", false),
        ListDef("hagezi_proplus", "HaGeZi Pro++", "Agresivnije od Pro; može nešto da pokvari", HAGEZI + "pro.plus.txt", false),
        ListDef("peter_lowe", "Peter Lowe", "Klasična lista reklamnih servera, mala", "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=hosts&showintro=0&mimetype=plaintext", false),
        ListDef("stevenblack", "StevenBlack hosts", "Objedinjena hosts lista, srednja", "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts", false),
        ListDef("tv_xiaomi", "TV: Xiaomi telemetrija", "Praćenje na Xiaomi uređajima i TV kutijama", HAGEZI + "native.xiaomi.txt", false),
        ListDef("tv_samsung", "TV: Samsung telemetrija", "Praćenje i reklame na Samsung TV-u", HAGEZI + "native.samsung.txt", false),
        ListDef("tv_lg", "TV: LG webOS telemetrija", "Praćenje i reklame na LG TV-u", HAGEZI + "native.lgwebos.txt", false),
        ListDef("tv_amazon", "TV: Amazon telemetrija", "Fire TV i Alexa praćenje", HAGEZI + "native.amazon.txt", false),
        ListDef("tv_huawei", "TV: Huawei telemetrija", "Praćenje na Huawei uređajima", HAGEZI + "native.huawei.txt", false),
        ListDef("tiktok", "TikTok praćenje", "Blokira TikTok trackere i reklame", HAGEZI + "native.tiktok.txt", false),
    )

    fun find(id: String): ListDef? = builtin.firstOrNull { it.id == id }
}

/** Small list that works before the first download finishes. */
object BuiltinDomains {
    val list = listOf(
        "doubleclick.net", "googleadservices.com", "googlesyndication.com", "pagead2.googlesyndication.com",
        "adservice.google.com", "adservice.google.rs", "ads.youtube.com", "googleads.g.doubleclick.net",
        "partnerad.l.doubleclick.net", "static.doubleclick.net", "securepubads.g.doubleclick.net",
        "tpc.googlesyndication.com", "imasdk.googleapis.com", "ad.doubleclick.net", "stats.g.doubleclick.net",
        "google-analytics.com", "analytics.google.com", "app-measurement.com", "firebaselogging.googleapis.com",
        "graph.facebook.com.edgekey.net", "an.facebook.com", "connect.facebook.net.edgekey.net",
        "adsmoloco.com", "applovin.com", "applvn.com", "unityads.unity3d.com", "unity3d.com.edgekey.net",
        "supersonicads.com", "ironsrc.com", "ironsource.mobi", "vungle.com", "chartboost.com", "adcolony.com",
        "inmobi.com", "mopub.com", "startapp.com", "tapjoy.com", "fyber.com", "smaato.net", "pubmatic.com",
        "rubiconproject.com", "openx.net", "criteo.com", "criteo.net", "adnxs.com", "taboola.com", "outbrain.com",
        "amazon-adsystem.com", "adsrvr.org", "casalemedia.com", "moatads.com", "scorecardresearch.com",
        "flurry.com", "branch.io", "adjust.com", "appsflyer.com", "kochava.com", "singular.net", "mixpanel.com",
        "bugsnag.com", "hotjar.com", "yandex.ru.mc", "mc.yandex.ru", "ads.twitter.com", "analytics.twitter.com",
        "ads.tiktok.com", "analytics.tiktok.com", "log.byteoversea.com", "ads.linkedin.com", "adform.net",
        "advertising.com", "adtech.de", "bidswitch.net", "contextweb.com", "lijit.com", "sharethrough.com",
        "teads.tv", "tremorhub.com", "spotxchange.com", "springserve.com", "freewheel.tv", "2mdn.net",
        "ads.pubmatic.com", "ads.mp.mydas.mobi", "ads.samsungads.com", "samsungads.com", "ad.samsungadhub.com",
        "ads.roku.com", "ads.lgappstv.com", "smartclip.net", "ads.yahoo.com", "adserver.yahoo.com",
    )
}
