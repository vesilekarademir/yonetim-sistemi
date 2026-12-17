package com.sporligi.yonetimsistemi.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * Saha randevusu (22. adım, V12): bir sahanın bir saatlik dilimi (09:00–21:00, tam saat) bir kullanıcı adına
 * ayrılır. İptal edilen randevu silinmez; durumu IPTAL olur ve slotu boşaltır.
 * Doluluk DB'de ux_venue_reservations_slot (iki aktif randevu) ve SL011/SL012 trigger'larıyla (maç) korunur.
 */
@Entity
@Table(name = "venue_reservations")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class VenueReservation {

    public static final String BEKLEMEDE = "BEKLEMEDE";
    public static final String AKTIF = "AKTIF";
    public static final String REDDEDILDI = "REDDEDILDI";
    public static final String IPTAL = "IPTAL";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "venue_id", nullable = false)
    private Venue venue;

    @Column(name = "reservation_date", nullable = false)
    private LocalDate reservationDate;

    @Column(name = "start_time", nullable = false)
    private LocalTime startTime;

    @Column(nullable = false, length = 100)
    private String purpose;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false, length = 10)
    @Builder.Default
    private String status = AKTIF;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;

    /** Onay/ret zamanı ve kararı veren yönetici (23. adım, V13). */
    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reviewed_by")
    private User reviewedBy;

    /** Ret gerekçesi (yalnızca REDDEDILDI). */
    @Column(name = "review_note", length = 200)
    private String reviewNote;
}
