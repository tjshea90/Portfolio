# Annualized returns — what was wrong (2026-12-05b)

Tj: "A few times claude told me that the portfolio app annualized return numbers in the app
are wrong. Figure out how they are calculated and fix it if needed."

## Where annualized returns appear
The ONLY annualized-return figures in the app are the ETF ones:
- ETF card facts grid "3Y / yr" and "5Y / yr" (ResearchScreen FactCell), alternatives
  "5Y +x%/yr", reason/read lines "+x%/yr over 5y";
- every Claude prompt that carries funds: `threeYearAnnualisedPct` / `fiveYearAnnualisedPct`
  (EtfReviewBridge.fundJson, ResearchBridge rows);
- the ranking: EtfScore.best (screen stage) and EtfScore.deep's long-run pillar (20 pts),
  which PREFERRED these "published NAV" values over the app's own computed CAGR.
No portfolio-level annualized/XIRR figure exists.

## The bug
`EtfScreener.rowOf` read Yahoo's `annualReturnNavY3` / `annualReturnNavY5` as trailing 3- and
5-year ANNUALISED returns. They are not. Measured live 2026-12-05 against Yahoo chart adjclose:
they are single CALENDAR-YEAR NAV returns — Y3 = calendar 2023, Y5 = calendar 2021 (and
unchanged since the September fixture). Same in `bond_etfs`.

| fund | Yahoo Y3 | Yahoo Y5 | cal 2023 | cal 2021 | real 3y/yr | real 5y/yr | app estimate 3y / 5y |
|---|---|---|---|---|---|---|---|
| VOO  | 26.25 | 28.66 | 26.32 | 28.79 | 16.54 | 10.36 | 16.50 / 10.10 |
| QQQ  | 54.76 | 27.24 | 54.86 | 27.42 | 17.41 | 11.08 | 17.40 / 10.96 |
| SCHD | 4.58  | 29.78 | 4.54  | 29.88 | 15.77 | 9.45  | 15.35 / 8.94 |
| GLD  | 13.35 | -4.14 | 12.69 | -4.15 | 21.89 | 15.17 | 21.89 / 15.17 |
| SMH  | 73.22 | 42.24 | 73.38 | 42.13 | 36.29 | 23.91 | 36.28 / 23.60 |
| VEA  | 17.77 | 11.49 | 17.93 | 11.66 | 15.18 | 8.83  | 15.16 / 8.55 |

"app estimate" = the app's existing fallback (5y weekly spark price CAGR compounded with the
current yield). Across 23 funds it is within ~0.5%/yr of the true total return for most and
~1%/yr at worst (JEPI 5y -1.3, XLE 5y -1.0, VCIT 5y +0.95: funds whose payout changed a lot).

## Fix
1. Stop reading `annualReturnNavY3/Y5` as annualised returns (EtfScreener.rowOf) — documented
   so nobody re-adds them.
2. 3y/5y annualised returns come from the fund's own five-year price record (+ yield), one
   scale for every ranked fund; where Yahoo's quoteSummary `fundPerformance.trailingReturns`
   (Morningstar, exact) is already being fetched with the holdings, show/send that instead.
3. Labels: card + prompt say what each number is (trailing, annualised, total return, and
   whether estimated), so Tj and Claude read the same thing.
4. Cached ETF lists built with the bad numbers are rebuilt on first open after the update.
