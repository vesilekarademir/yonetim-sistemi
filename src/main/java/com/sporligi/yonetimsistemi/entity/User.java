package com.sporligi.yonetimsistemi.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Uygulama kullanıcısı. Rol: ADMIN (tüm yönetim), REFEREE (maç sonucu ve oyuncu istatistiği) ya da STUDENT
 * (kendisi kaydolur, randevu ister; onaylı bağlantıyla bir oyuncunun profilini görür).
 * Şifre BCrypt özeti olarak tutulur. Kullanıcı silinmez; pasif kullanıcı (active = false) giriş yapamaz.
 */
@Entity
@Table(name = "users")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class User {

    public static final String ADMIN = "ADMIN";
    public static final String REFEREE = "REFEREE";
    public static final String STUDENT = "STUDENT";

    public static final String BAGLANTI_BEKLEMEDE = "BEKLEMEDE";
    public static final String BAGLANTI_ONAYLANDI = "ONAYLANDI";
    public static final String BAGLANTI_REDDEDILDI = "REDDEDILDI";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 50)
    private String username;

    @Column(nullable = false)
    private String password;

    @Column(nullable = false, length = 20)
    @Builder.Default
    private String role = ADMIN;

    @Column(nullable = false)
    @Builder.Default
    private boolean active = true;

    /** 24. adım: öğrencinin bağlandığı oyuncu (yalnızca STUDENT). Durum BEKLEMEDE / ONAYLANDI / REDDEDILDI. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "player_id")
    private Player player;

    @Column(name = "player_link_status", length = 12)
    private String playerLinkStatus;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private LocalDateTime createdAt;
}
