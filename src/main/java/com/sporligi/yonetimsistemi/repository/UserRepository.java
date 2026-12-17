package com.sporligi.yonetimsistemi.repository;

import com.sporligi.yonetimsistemi.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import com.sporligi.yonetimsistemi.dto.BaglantiIstegi;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface UserRepository extends JpaRepository<User, Long> {

    /** Giriş: kullanıcı adı büyük-küçük harf farkı gözetilmeden eşlenir (ux_users_username_lower ile aynı kural). */
    @Query("SELECT u FROM User u WHERE lower(u.username) = lower(:username)")
    Optional<User> adIleBul(String username);

    @Query("SELECT count(u) > 0 FROM User u WHERE lower(u.username) = lower(:username)")
    boolean adKullaniliyor(String username);

    @Query("SELECT u FROM User u ORDER BY u.active DESC, u.role, lower(u.username)")
    List<User> liste();
    // ------------------------------------------------------------------ 24. adım: öğrenci–oyuncu bağlantısı

    @Query(value = """
            SELECT u.id AS "kullaniciId", u.username AS "kullanici", p.id AS "oyuncuId",
                   p.first_name || ' ' || p.last_name AS "oyuncu", p.student_number AS "ogrenciNo",
                   (SELECT t.name FROM team_players tp JOIN teams t ON t.id = tp.team_id
                     WHERE tp.player_id = p.id AND tp.left_at IS NULL) AS "takim",
                   EXISTS (SELECT 1 FROM users o WHERE o.player_id = p.id AND o.player_link_status = 'ONAYLANDI') AS "baskaHesapta"
              FROM users u
              JOIN players p ON p.id = u.player_id
             WHERE u.player_link_status = 'BEKLEMEDE' AND u.active
             ORDER BY u.created_at, u.id
            """, nativeQuery = true)
    List<BaglantiIstegi> bekleyenBaglantilar();

    @Query(value = "SELECT count(*) FROM users WHERE player_link_status = 'BEKLEMEDE' AND active", nativeQuery = true)
    long bekleyenBaglantiSayisi();

    @Query("SELECT count(u) > 0 FROM User u WHERE u.player.id = :oyuncuId AND u.playerLinkStatus = 'ONAYLANDI' AND u.id <> :haricId")
    boolean oyuncuBaskaHesapta(@Param("oyuncuId") Long oyuncuId, @Param("haricId") Long haricId);

    /** Takım ve oyuncu sayfalarındaki "Öğrenci hesabı" rozeti: onaylı bağlantısı olan oyuncular. */
    @Query("SELECT u.player.id FROM User u WHERE u.playerLinkStatus = 'ONAYLANDI'")
    Set<Long> hesapliOyuncular();

    /** Onaylanan bağlantının oyuncusuna ait diğer bekleyen istekler reddedilir. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE User u SET u.playerLinkStatus = 'REDDEDILDI' WHERE u.player.id = :oyuncuId AND u.playerLinkStatus = 'BEKLEMEDE' AND u.id <> :haricId")
    int digerBaglantilariReddet(@Param("oyuncuId") Long oyuncuId, @Param("haricId") Long haricId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u LEFT JOIN FETCH u.player WHERE u.id = :id")
    Optional<User> kilitliBul(@Param("id") Long id);

    @Query("SELECT u FROM User u LEFT JOIN FETCH u.player WHERE lower(u.username) = lower(:username)")
    Optional<User> oyuncusuylaBul(@Param("username") String username);
}
