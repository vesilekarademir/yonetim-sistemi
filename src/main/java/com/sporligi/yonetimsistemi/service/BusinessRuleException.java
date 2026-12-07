package com.sporligi.yonetimsistemi.service;

/**
 * Bir iş kuralı ihlali. Mesajı Türkçedir ve doğrudan kullanıcıya gösterilebilir.
 * Hem servisteki kontrollerden hem de çevrilmiş DB hatalarından (SL001/SL002/SL003, saha slotu) gelir.
 */
public class BusinessRuleException extends RuntimeException {

    public BusinessRuleException(String message) {
        super(message);
    }

    public BusinessRuleException(String message, Throwable cause) {
        super(message, cause);
    }
}
