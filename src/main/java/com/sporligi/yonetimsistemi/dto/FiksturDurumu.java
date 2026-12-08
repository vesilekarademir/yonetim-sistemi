package com.sporligi.yonetimsistemi.dto;

/**
 * Turnuva detayındaki "Fikstür" bölümünün verisi.
 *
 * @param durum   YOK (maç yok, oluşturulabilir) | TASLAK (yalnızca TASLAK/IPTAL maç var, yeniden oluşturulabilir)
 *                | KILITLI (planlanmış veya oynanmış maç var)
 * @param engel   oluşturmayı engelleyen neden (ör. onaylı takım 2'den az, kilitli fikstür); yoksa null
 * @param basvuruAcik iptal edilmemiş maç yok: fikstür oluşturulunca başvurular kapanacak
 */
public record FiksturDurumu(String durum, long onayliTakim, long bekleyenBasvuru, long macSayisi,
                            boolean basvuruAcik, String engel,
                            int tekTur, int tekMac, int ciftTur, int ciftMac) {

    public boolean bayVar() {
        return onayliTakim >= 2 && onayliTakim % 2 == 1;
    }

    public boolean olusturulabilir() {
        return engel == null;
    }
}
