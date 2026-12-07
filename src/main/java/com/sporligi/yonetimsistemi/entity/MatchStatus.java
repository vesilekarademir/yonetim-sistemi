package com.sporligi.yonetimsistemi.entity;

/**
 * Maç durumu. Veritabanında ck_matches_status ile aynı değerler zorunludur.
 * TASLAK: fikstürde var, saha/tarih/saat henüz atanmamış olabilir.
 * PLANLANDI / OYNANDI: saha, tarih ve saat dolu olmak zorunda (ck_matches_scheduling).
 */
public enum MatchStatus {
    TASLAK,
    PLANLANDI,
    OYNANDI,
    IPTAL
}
