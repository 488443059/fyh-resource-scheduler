package io.github.fyh.core.metadata;

import io.github.fyh.annotation.FyhRange;
import io.github.fyh.core.filter.FilterType;
import lombok.Getter;
import lombok.Setter;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;

/**
 * Resource metadata holder containing all parsed annotation information
 */
@Getter
@Setter
public class ResourceMetadata {
    
    private final Class<?> resourceClass;
    
    /**
     * Deduplication key field (defaults to idField if not specified)
     */
    private Field distinctKeyField;
    
    /**
     * Equality dimensions: dimension name -> field
     */
    private final Map<String, Field> eqDimensions = new HashMap<>();
    
    /**
     * Range dimensions: dimension name -> field
     */
    private final Map<String, Field> rangeDimensions = new HashMap<>();
    
    /**
     * Range types: dimension name -> type
     */
    private final Map<String, FyhRange.RangeType> rangeTypes = new HashMap<>();
    
    /**
     * Tokenize dimensions: dimension name -> tokenize info
     */
    private final Map<String, TokenizeInfo> tokenizeDimensions = new HashMap<>();

    /**
     * Refresh check fields (cached fields with @FyhRefresh annotation)
     */
    private final Field[] refreshFields;
    
    public ResourceMetadata(Class<?> resourceClass) {
        this.resourceClass = resourceClass;
        this.refreshFields = findRefreshFields(resourceClass);
    }

    /**
     * Find all fields annotated with @FyhRefresh
     */
    private Field[] findRefreshFields(Class<?> clazz) {
        return java.util.Arrays.stream(clazz.getDeclaredFields())
                .filter(field -> field.isAnnotationPresent(io.github.fyh.annotation.FyhRefresh.class))
                .toArray(Field[]::new);
    }
    
    public void addEqDimension(String dimension, Field field, FilterType type) {
        if (type == FilterType.EQ || type == FilterType.TOKENIZE) {
            eqDimensions.put(dimension, field);
        }
    }
    
    public void addRangeDimension(String dimension, Field field, FyhRange.RangeType type) {
        rangeDimensions.put(dimension, field);
        rangeTypes.put(dimension, type);
    }
    
    public void addTokenizeDimension(String dimension, Field field, String delimiter, boolean trim) {
        tokenizeDimensions.put(dimension, new TokenizeInfo(field, delimiter, trim));
        eqDimensions.put(dimension, field);
    }
}
