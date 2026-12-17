package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.dto.BaglantiIstegi;
import com.sporligi.yonetimsistemi.entity.Player;
import com.sporligi.yonetimsistemi.entity.User;
import com.sporligi.yonetimsistemi.repository.PlayerRepository;
import com.sporligi.yonetimsistemi.repository.UserRepository;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 24. adım: öğrenci hesabını bir oyuncuya bağlama. Öğrenci öğrenci numarasını yazar; eşleşen oyuncuya
 * BEKLEMEDE bağlantı oluşur, yönetici onaylayınca (ONAYLANDI) öğrenci Profilim'de takımını ve istatistiklerini görür.
 * Bir oyuncunun tek onaylı hesabı olur (DB: ux_users_player_approved).
 */
@Service
@Transactional
public class OyuncuBaglantiService {

    public static final String NO_GEREKLI = "Öğrenci numaranızı yazın.";
    public static final String NO_YOK = "Bu öğrenci numarasıyla kayıtlı oyuncu yok. Numaranızı kontrol edin ya da takımınızın yöneticiye başvurmasını isteyin.";
    public static final String BASKA_HESAPTA = "Bu oyuncu başka bir öğrenci hesabına bağlı. Bir yanlışlık varsa yöneticiyle görüşün.";
    public static final String ZATEN_BAGLI = "Hesabınız zaten bir oyuncuya bağlı.";
    public static final String YALNIZ_OGRENCI = "Yalnızca öğrenci hesabı bir oyuncuya bağlanabilir.";
    public static final String BEKLEMIYOR = "Yalnızca onay bekleyen bir bağlantı onaylanır ya da reddedilir.";

    private final UserRepository userRepository;
    private final PlayerRepository playerRepository;
    private final DbErrorTranslator dbErrorTranslator;

    public OyuncuBaglantiService(UserRepository userRepository, PlayerRepository playerRepository,
                                 DbErrorTranslator dbErrorTranslator) {
        this.userRepository = userRepository;
        this.playerRepository = playerRepository;
        this.dbErrorTranslator = dbErrorTranslator;
    }

    /** Öğrencinin bağlantı isteği (kayıtta ya da Profilim'den). Önceki bekleyen ya da reddedilen isteğin yerini alır. */
    public User iste(User u, String ogrenciNo) {
        if (!User.STUDENT.equals(u.getRole())) {
            throw new BusinessRuleException(YALNIZ_OGRENCI);
        }
        if (User.BAGLANTI_ONAYLANDI.equals(u.getPlayerLinkStatus())) {
            throw new BusinessRuleException(ZATEN_BAGLI);
        }
        String no = ogrenciNo == null ? "" : ogrenciNo.trim();
        if (no.isEmpty()) {
            throw new BusinessRuleException(NO_GEREKLI);
        }
        Player p = playerRepository.findByStudentNumber(no).orElseThrow(() -> new BusinessRuleException(NO_YOK));
        if (userRepository.oyuncuBaskaHesapta(p.getId(), u.getId() == null ? -1L : u.getId())) {
            throw new BusinessRuleException(BASKA_HESAPTA);
        }
        u.setPlayer(p);
        u.setPlayerLinkStatus(User.BAGLANTI_BEKLEMEDE);
        return kaydet(u);
    }

    public User iste(String kullaniciAdi, String ogrenciNo) {
        return iste(kullanici(kullaniciAdi), ogrenciNo);
    }

    /** Yönetici onayı: bağlantı kesinleşir, aynı oyuncu için bekleyen diğer istekler reddedilir. */
    public User onayla(Long kullaniciId) {
        User u = bekleyen(kullaniciId);
        if (userRepository.oyuncuBaskaHesapta(u.getPlayer().getId(), u.getId())) {
            throw new BusinessRuleException(BASKA_HESAPTA);
        }
        u.setPlayerLinkStatus(User.BAGLANTI_ONAYLANDI);
        kaydet(u);
        userRepository.digerBaglantilariReddet(u.getPlayer().getId(), u.getId());
        return u;
    }

    public User reddet(Long kullaniciId) {
        User u = bekleyen(kullaniciId);
        u.setPlayerLinkStatus(User.BAGLANTI_REDDEDILDI);
        return kaydet(u);
    }

    @Transactional(readOnly = true)
    public List<BaglantiIstegi> bekleyenler() {
        return userRepository.bekleyenBaglantilar();
    }

    @Transactional(readOnly = true)
    public long bekleyenSayisi() {
        return userRepository.bekleyenBaglantiSayisi();
    }

    @Transactional(readOnly = true)
    public Set<Long> hesapliOyuncular() {
        return userRepository.hesapliOyuncular();
    }

    /** Profilim: kullanıcı ve (varsa) bağlı oyuncusu. */
    @Transactional(readOnly = true)
    public User profil(String kullaniciAdi) {
        return kullanici(kullaniciAdi);
    }

    /** Onaylı bağlantının oyuncu id'si (oyuncu sayfasındaki "Bu sizsiniz" notu). */
    @Transactional(readOnly = true)
    public Optional<Long> onayliOyuncu(String kullaniciAdi) {
        return userRepository.oyuncusuylaBul(kullaniciAdi)
                .filter(u -> User.BAGLANTI_ONAYLANDI.equals(u.getPlayerLinkStatus()))
                .map(u -> u.getPlayer().getId());
    }

    private User bekleyen(Long kullaniciId) {
        User u = userRepository.kilitliBul(kullaniciId)
                .orElseThrow(() -> new BusinessRuleException("Kullanıcı bulunamadı: " + kullaniciId));
        if (!User.BAGLANTI_BEKLEMEDE.equals(u.getPlayerLinkStatus())) {
            throw new BusinessRuleException(BEKLEMIYOR);
        }
        return u;
    }

    private User kullanici(String kullaniciAdi) {
        return userRepository.oyuncusuylaBul(kullaniciAdi)
                .orElseThrow(() -> new BusinessRuleException("Kullanıcı bulunamadı: " + kullaniciAdi));
    }

    private User kaydet(User u) {
        try {
            return userRepository.saveAndFlush(u);
        } catch (DataAccessException e) {
            throw dbErrorTranslator.translate(e).orElseThrow(() -> e);
        }
    }
}
