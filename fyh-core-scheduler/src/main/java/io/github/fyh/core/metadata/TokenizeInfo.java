package io.github.fyh.core.metadata;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.lang.reflect.Field;

/**
 * Tokenize dimension information
 */
@Data
@AllArgsConstructor
public class TokenizeInfo {
    
    private final Field field;
    private final String delimiter;
    private final boolean trim;
}
