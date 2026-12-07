19. Amatör Spor Ligi Yönetim Sistemi
Kısa açıklama: Üniversite içi futbol, basketbol veya voleybol turnuvalarının yönetildiği bir web uygulamasıdır. Takımlar, oyuncular ve maç sonuçları sisteme kaydedilir; puan durumu (lig tablosu) maç sonuçlarından JOIN ve aggregate sorgularla otomatik hesaplanır. Bir takımın aynı turnuvada aynı gün iki maç oynamaması kısıt olarak denetlenir.
Teknoloji: Java (Spring Boot) + PostgreSQL + Thymeleaf
Temel özellikler
• Turnuva oluşturma ve takımların turnuvaya başvuru/kayıt işlemleri
• Fikstür oluşturma; maçlara saha ve tarih ataması
• Maç sonucu girişi ve puan durumunun otomatik hesaplanması
• JOIN ve aggregate sorgularla galibiyet/beraberlik/mağlubiyet istatistikleri
• Bir takımın aynı gün iki maçının olmamasını denetleyen kısıt
• Oyuncu transferi ve kadro güncelleme işlemleri
• Gol/sayı kralı gibi bireysel istatistik sıralamalarının listelenmesi
• Saha (venue) müsaitlik takviminin yönetilmesi
Veritabanı şeması ipucu: Yaklaşık 8 tablo: users, teams, players, team_players, tournaments, matches, match_results, venues
İlişkiler:
• Tournament 1:N Match — bir turnuvada birden çok maç oynanır
• Team N:N Player → team_players ile kadrolar tutulur
• Team 1:N Match — home_team_id ve away_team_id ile iki FK üzerinden
• Venue 1:N Match — bir saha birden çok maça ev sahipliği yapar
Ekstra puan: Maç sonrası oyuncu performans puanları girilerek sezon boyunca bir oyuncunun form değişimini gösteren basit bir grafik (sparkline) eklemek.
