package com.expensetracker.expensetracker.security;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Put on a column to keep it encrypted in the database while the code reads and writes plain text. */
@Component
@Converter
@RequiredArgsConstructor
public class EncryptedText implements AttributeConverter<String, String> {

    private final TokenCipher cipher;

    @Override
    public String convertToDatabaseColumn(String text) {
        return cipher.encrypt(text);
    }

    @Override
    public String convertToEntityAttribute(String stored) {
        return cipher.decrypt(stored);
    }
}
