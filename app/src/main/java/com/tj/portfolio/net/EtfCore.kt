package com.tj.portfolio.net

/**
 * THE FUNDS YAHOO'S SCREENS LEAVE OUT (2026-12-05).
 *
 * Measured live on 2026-12-05 against the three screens [EtfScreener] reads (908 funds): 38 of
 * the 86 most widely held US ETFs are simply not on them - VTI, IWM, VXUS, VWO, IEMG, BND, AGG,
 * TLT, VNQ, DIA, RSP, JEPI and others. Until now the app could only ask Claude to name them; the
 * ranking itself could never contain them, which on a list headed "best ETFs" is a hole you can
 * drive a total-market fund through.
 *
 * So the ranking now asks for these by name, with ONE batched `v7/finance/quote` request
 * ([EtfQuotes]) for whichever of them the screens did not already return. That quote carries
 * the same fund fields as the screens (expense ratio, assets, YTD, three-month return, moving
 * averages, bid/ask) but no 3- or 5-year NAV return, which the ranking computes from five years
 * of weekly prices instead (see [EtfHistory]).
 *
 * WHAT BELONGS HERE: plain, unleveraged, widely held funds - the core-and-satellite building
 * blocks a person actually chooses between. Nothing here is a recommendation: every fund on
 * this list is scored by exactly the same arithmetic as the 900 the screens supply, and most of
 * them will not make the top forty. Membership only guarantees a fund is LOOKED AT.
 *
 * Kept under 100 so the request can never exceed two batches of 50 even with every one missing.
 */
object EtfCore {

    /** The list id these rows carry in [com.tj.portfolio.data.EtfRow.lists]. */
    const val LIST = "core"

    /** Funds pulled in because Tj holds them or Claude named them - scored, not curated. */
    const val EXTRA_LIST = "extra"

    val SYMBOLS: List<String> = listOf(
        // US total market and large cap
        "VOO", "IVV", "SPY", "SPLG", "VTI", "ITOT", "SCHB", "SCHX", "VV", "QQQ", "QQQM",
        "DIA", "RSP", "MGK",
        // US style and dividend
        "VUG", "SCHG", "IWF", "SPYG", "VTV", "SCHV", "IWD", "SPYV", "SCHD", "VYM", "DGRO",
        "VIG", "NOBL", "HDV", "DVY",
        // US mid and small cap
        "IJH", "MDY", "VO", "IWR", "IWM", "IJR", "VB", "SCHA", "AVUV",
        // International
        "VXUS", "IXUS", "VEA", "IEFA", "EFA", "SCHF", "VWO", "IEMG", "EEM", "VT", "ACWI",
        // Bonds and cash
        "BND", "AGG", "BNDX", "SCHZ", "TLT", "IEF", "SHY", "GOVT", "VGIT", "VGSH", "BSV",
        "BIV", "VCIT", "VCSH", "LQD", "HYG", "JNK", "MUB", "VTEB", "TIP", "SCHP", "SGOV", "BIL",
        // Real estate
        "VNQ", "SCHH",
        // Sectors
        "XLK", "VGT", "SMH", "SOXX", "XLF", "XLV", "XLE", "XLI", "XLY", "XLP", "XLU", "XLB",
        "XLRE", "XLC",
        // Commodities and income
        "GLD", "IAU", "SLV", "JEPI", "JEPQ"
    )

    private val SET: Set<String> = SYMBOLS.toHashSet()

    fun contains(symbol: String): Boolean = symbol.uppercase() in SET
}
