package com.sporligi.yonetimsistemi.dto;

import java.util.List;

/** Fikstür ekranında bir tur kartı: maçlar ve bay geçen takımlar. */
public record FiksturTuru(int no, List<FiksturSatiri> maclar, List<String> baylar) {
}
