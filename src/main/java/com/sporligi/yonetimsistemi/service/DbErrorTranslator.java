package com.sporligi.yonetimsistemi.service;

import org.springframework.stereotype.Component;

import java.sql.SQLException;
import java.util.Optional;

/**
 * Veritabanı trigger ve kısıt hatalarını Türkçe iş kuralı mesajına çevirir.
 *
 * Hata kodları V3__same_day_trigger.sql'deki RAISE ... USING ERRCODE değerleridir.
 * PostgreSQL sürücüsü runtime scope'ta olduğu için yalnızca java.sql.SQLException ve
 * Hibernate'in ConstraintViolationException'ı kullanılır.
 */
@Component
public class DbErrorTranslator {

    static final String SL001_MESAJ = "Takımlardan biri bu turnuvada aynı gün başka bir maça çıkıyor.";
    static final String SL002_MESAJ = "İstatistik girilen takım bu maçta oynamıyor.";
    static final String SL003_MESAJ = "Oyuncu maç tarihinde bu takımın kadrosunda değil ya da maçın tarihi atanmamış.";
    static final String SAHA_DOLU_MESAJ = "Saha bu tarih ve saatte dolu.";

    private static final String UNIQUE_VIOLATION = "23505";
    private static final String VENUE_SLOT_INDEX = "ux_matches_venue_slot";

    /** Tanınan bir hata ise Türkçe mesajlı istisnayı, değilse boş döner. */
    public Optional<BusinessRuleException> translate(Throwable error) {
        String constraintName = null;
        for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof org.hibernate.exception.ConstraintViolationException cve
                    && cve.getConstraintName() != null) {
                constraintName = cve.getConstraintName();
            }
            if (t instanceof SQLException sql && sql.getSQLState() != null) {
                switch (sql.getSQLState()) {
                    case "SL001": return Optional.of(new BusinessRuleException(SL001_MESAJ, error));
                    case "SL002": return Optional.of(new BusinessRuleException(SL002_MESAJ, error));
                    case "SL003": return Optional.of(new BusinessRuleException(SL003_MESAJ, error));
                    case UNIQUE_VIOLATION:
                        if (VENUE_SLOT_INDEX.equals(constraintName)
                                || String.valueOf(sql.getMessage()).contains(VENUE_SLOT_INDEX)) {
                            return Optional.of(new BusinessRuleException(SAHA_DOLU_MESAJ, error));
                        }
                        break;
                    default:
                        break;
                }
            }
        }
        return Optional.empty();
    }
}
