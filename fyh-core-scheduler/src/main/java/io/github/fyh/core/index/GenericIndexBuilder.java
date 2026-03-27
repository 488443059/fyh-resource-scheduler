package io.github.fyh.core.index;

import io.github.fyh.annotation.FyhRange;
import io.github.fyh.core.filter.Filter;
import io.github.fyh.core.filter.FilterType;
import io.github.fyh.core.filter.OperatorType;
import io.github.fyh.core.metadata.ResourceMetadata;
import io.github.fyh.core.metadata.TokenizeInfo;
import lombok.extern.slf4j.Slf4j;
import org.roaringbitmap.RoaringBitmap;

import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Generic index builder using RoaringBitmap for efficient storage and querying
 *
 * @param <T> Resource type
 */
@Slf4j
public class GenericIndexBuilder<T> {

    private final ResourceMetadata metadata;

    /**
     * Equality index: dimension#value -> bitmap of internal IDs
     */
    private final ConcurrentHashMap<String, RoaringBitmap> eqIndex;

    /**
     * Range index: dimension -> TreeMap<value, bitmap of internal IDs>
     */
    private final ConcurrentHashMap<String, TreeMap<Long, RoaringBitmap>> rangeIndex;

    /**
     * Resource cache: internal ID -> resource object
     */
    private final ConcurrentHashMap<Integer, T> resourceMap;

    public GenericIndexBuilder(ResourceMetadata metadata) {
        this.metadata = metadata;
        this.eqIndex = new ConcurrentHashMap<>();
        this.rangeIndex = new ConcurrentHashMap<>();
        this.resourceMap = new ConcurrentHashMap<>();
    }

    /**
     * Index a single resource
     */
    public void indexResource(T resource, int internalId) {
        T oldResource = resourceMap.get(internalId);
        if (oldResource != null && !refreshResource(oldResource, resource)) {
            return;
        }

        removeResource(internalId);
        resourceMap.put(internalId, resource);

        // Index equality dimensions (excluding tokenize)
        for (Map.Entry<String, Field> entry : metadata.getEqDimensions().entrySet()) {
            indexEqDimension(entry.getKey(), entry.getValue(), resource, internalId);
        }

        // Index tokenize dimensions
        for (Map.Entry<String, TokenizeInfo> entry : metadata.getTokenizeDimensions().entrySet()) {
            indexTokenizeDimension(entry.getKey(), entry.getValue(), resource, internalId);
        }

        // Index range dimensions
        for (Map.Entry<String, Field> entry : metadata.getRangeDimensions().entrySet()) {
            String dimension = entry.getKey();
            Field field = entry.getValue();
            indexRangeDimension(dimension, field, resource, internalId);
        }
    }

    /**
     * Index equality dimension
     */
    private void indexEqDimension(String dimension, Field field, T resource, int internalId) {
        try {
            Object value = field.get(resource);
            if (value != null) {
                String key = dimension + "#" + value;
                eqIndex.computeIfAbsent(key, k -> new RoaringBitmap()).add(internalId);
            }
        } catch (IllegalAccessException e) {
            log.error("Failed to access field: {}", field.getName(), e);
        }
    }

    /**
     * Index tokenize dimension
     */
    private void indexTokenizeDimension(String dimension, TokenizeInfo tokenizeInfo, T resource, int internalId) {
        Field field = tokenizeInfo.getField();
        try {
            Object value = field.get(resource);
            if (value == null) {
                return;
            }

            boolean trim = tokenizeInfo.isTrim();
            String strValue = trim ? value.toString().trim() : value.toString();

            String delimiter = tokenizeInfo.getDelimiter();
            if (delimiter == null || delimiter.isEmpty()) {
                log.warn("Null or empty delimiter for dimension: {}, using default comma", dimension);
                delimiter = ",";
            }

            String[] tokens = strValue.split(delimiter);
            if (tokens.length == 0) {
                return;
            }

            for (String token : tokens) {
                if (!token.isEmpty()) {
                    String key = dimension + "#" + token;
                    eqIndex.computeIfAbsent(key, k -> new RoaringBitmap()).add(internalId);
                }
            }
        } catch (IllegalAccessException e) {
            log.error("Failed to access field: {}", field.getName(), e);
        }
    }

    /**
     * Index range dimension
     */
    private void indexRangeDimension(String dimension, Field field, T resource, int internalId) {
        try {
            Object value = field.get(resource);
            if (value != null) {
                long longVal = convertToLong(value, metadata.getRangeTypes().get(dimension));
                rangeIndex.computeIfAbsent(dimension, k -> new TreeMap<>())
                        .computeIfAbsent(longVal, k -> new RoaringBitmap())
                        .add(internalId);
            }
        } catch (IllegalAccessException e) {
            log.error("Failed to access field: {}", field.getName(), e);
        }
    }

    /**
     * Apply filters and return matching bitmap
     */
    public RoaringBitmap applyFilters(List<Filter> filters) {
        if (filters == null || filters.isEmpty()) {
            return new RoaringBitmap();
        }

        RoaringBitmap result = null;

        for (Filter filter : filters) {
            RoaringBitmap bitmap = null;

            if (filter.getType() == FilterType.EQ) {
                String key = filter.getDimension() + "#" + filter.getValue();
                bitmap = eqIndex.get(key);
            } else if (filter.getType() == FilterType.TOKENIZE) {
                Object value = filter.getValue();
                String delimiter = filter.getDelimiter();
                RoaringBitmap integers = new RoaringBitmap();
                for (String token : value.toString().split(delimiter)) {
                    String key = filter.getDimension() + "#" + token;
                    RoaringBitmap tokenBitmap = eqIndex.get(key);
                    if (tokenBitmap != null) {
                        applyOperator(integers, tokenBitmap, filter.getSubOperatorType());
                    }
                }
                bitmap = integers;
            } else if (filter.getType() == FilterType.RANGE) {
                bitmap = queryRange(filter.getDimension(), filter.getMinValue(), filter.getMaxValue());
            } else {
                continue;
            }

            if (bitmap == null) {
                return new RoaringBitmap();
            }

            if (result == null) {
                result = bitmap.clone();
            } else {
                applyOperator(result, bitmap, filter.getOperatorType());
            }
        }

        return result != null ? result : new RoaringBitmap();
    }

    /**
     * Range query using TreeMap
     */
    private RoaringBitmap queryRange(String dimension, Object min, Object max) {
        TreeMap<Long, RoaringBitmap> treeMap = rangeIndex.get(dimension);
        if (treeMap == null) {
            return new RoaringBitmap();
        }

        FyhRange.RangeType rangeType = metadata.getRangeTypes().get(dimension);
        long minVal = min != null ? convertToLong(min, rangeType) : Long.MIN_VALUE;
        long maxVal = max != null ? convertToLong(max, rangeType) : Long.MAX_VALUE;

        Map<Long, RoaringBitmap> subMap = treeMap.subMap(minVal, true, maxVal, true);
        if (subMap.isEmpty()) {
            return new RoaringBitmap();
        }

        RoaringBitmap result = new RoaringBitmap();
        for (RoaringBitmap bitmap : subMap.values()) {
            result.or(bitmap);
        }
        return result;
    }

    /**
     * Apply logical operator to bitmaps
     */
    private void applyOperator(RoaringBitmap result, RoaringBitmap bitmap, OperatorType operatorType) {
        switch (operatorType) {
            case AND:
                result.and(bitmap);
                break;
            case OR:
                result.or(bitmap);
                break;
            case NOT:
                result.andNot(bitmap);
                break;
        }
    }

    /**
     * Get resource by internal ID
     */
    public T getResource(int internalId) {
        return resourceMap.get(internalId);
    }

    /**
     * Remove resource by internal ID
     */
    public void removeResource(int internalId) {
        T resource = resourceMap.remove(internalId);
        if (resource != null) {
            removeFromIndexes(resource, internalId);
        }
    }

    /**
     * Remove resource from all indexes
     */
    private void removeFromIndexes(T resource, int internalId) {
        // Remove from equality indexes
        for (Map.Entry<String, Field> entry : metadata.getEqDimensions().entrySet()) {
            removeEqIndex(entry.getKey(), entry.getValue(), resource, internalId);
        }

        // Remove from tokenize indexes
        for (Map.Entry<String, TokenizeInfo> entry : metadata.getTokenizeDimensions().entrySet()) {
            removeTokenizeIndex(entry.getKey(), entry.getValue(), resource, internalId);
        }

        // Remove from range indexes
        for (Map.Entry<String, Field> entry : metadata.getRangeDimensions().entrySet()) {
            removeRangeIndex(entry.getKey(), entry.getValue(), resource, internalId);
        }
    }

    /**
     * Remove from equality index
     */
    private void removeEqIndex(String dimension, Field field, T resource, int internalId) {
        try {
            Object value = field.get(resource);
            if (value != null) {
                String key = dimension + "#" + value;
                RoaringBitmap bitmap = eqIndex.get(key);
                if (bitmap != null) {
                    bitmap.remove(internalId);
                    if (bitmap.isEmpty()) {
                        eqIndex.remove(key);
                    }
                }
            }
        } catch (IllegalAccessException e) {
            log.error("Failed to access field: {}", field.getName(), e);
        }
    }

    /**
     * Remove from tokenize index
     */
    private void removeTokenizeIndex(String dimension, TokenizeInfo tokenizeInfo, T resource, int internalId) {
        try {
            Field field = tokenizeInfo.getField();
            Object value = field.get(resource);
            if (value == null) {
                return;
            }

            String delimiter = tokenizeInfo.getDelimiter();
            boolean trim = tokenizeInfo.isTrim();
            String strValue = trim ? value.toString().trim() : value.toString();
            String[] tokens = strValue.split(delimiter);

            for (String token : tokens) {
                String trimmedToken = trim ? token.trim() : token;
                if (!trimmedToken.isEmpty()) {
                    String key = dimension + "#" + trimmedToken;
                    RoaringBitmap bitmap = eqIndex.get(key);
                    if (bitmap != null) {
                        bitmap.remove(internalId);
                        if (bitmap.isEmpty()) {
                            eqIndex.remove(key);
                        }
                    }
                }
            }
        } catch (IllegalAccessException e) {
            log.error("Failed to access field: {}", tokenizeInfo.getField().getName(), e);
        }
    }

    /**
     * Remove from range index
     */
    private void removeRangeIndex(String dimension, Field field, T resource, int internalId) {
        try {
            Object value = field.get(resource);
            if (value != null) {
                long longVal = convertToLong(value, metadata.getRangeTypes().get(dimension));
                TreeMap<Long, RoaringBitmap> treeMap = rangeIndex.get(dimension);
                if (treeMap != null) {
                    RoaringBitmap bitmap = treeMap.get(longVal);
                    if (bitmap != null) {
                        bitmap.remove(internalId);
                        if (bitmap.isEmpty()) {
                            treeMap.remove(longVal);
                        }
                    }
                }
            }
        } catch (IllegalAccessException e) {
            log.error("Failed to access field: {}", field.getName(), e);
        }
    }

    /**
     * Convert value to long based on range type
     */
    private long convertToLong(Object value, FyhRange.RangeType type) {
        if (value == null) {
            throw new IllegalArgumentException("Value cannot be null");
        }

        if (type == null || type == FyhRange.RangeType.LONG) {
            if (value instanceof Number) {
                return ((Number) value).longValue();
            } else {
                return Long.parseLong(value.toString());
            }
        } else if (type == FyhRange.RangeType.DOUBLE) {
            if (value instanceof Number) {
                return Double.doubleToRawLongBits(((Number) value).doubleValue());
            } else {
                return Double.doubleToRawLongBits(Double.parseDouble(value.toString()));
            }
        } else if (type == FyhRange.RangeType.DATE) {
            if (value instanceof Number) {
                return ((Number) value).longValue();
            } else {
                return Long.parseLong(value.toString());
            }
        }

        throw new IllegalArgumentException("Unsupported range type: " + type);
    }

    /**
     * Get current resource count
     */
    public int size() {
        return resourceMap.size();
    }

    public boolean refreshResource(T oldResource, T newResource) {
        if (oldResource == null || newResource == null) {
            return true;
        }

        try {
            // Use cached refresh fields from metadata
            Field[] refreshFields = metadata.getRefreshFields();

            if (refreshFields != null && refreshFields.length > 0) {
                // Check only fields with @FyhRefresh annotation
                for (Field field : refreshFields) {
                    field.setAccessible(true);

                    Object oldValue = field.get(oldResource);
                    Object newValue = field.get(newResource);

                    if (!Objects.equals(oldValue, newValue)) {
                        log.debug("Resource refresh detected: field={}, oldValue={}, newValue={}",
                                field.getName(), oldValue, newValue);
                        return true;
                    }
                }
                return false;
            } else {
                // Fallback: check all fields if no @FyhRefresh annotations found
                for (Field field : metadata.getResourceClass().getDeclaredFields()) {
                    if (field.isSynthetic()) {
                        continue;
                    }

                    field.setAccessible(true);

                    Object oldValue = field.get(oldResource);
                    Object newValue = field.get(newResource);

                    if (!Objects.equals(oldValue, newValue)) {
                        log.debug("Resource refresh detected (default check): field={}, oldValue={}, newValue={}",
                                field.getName(), oldValue, newValue);
                        return true;
                    }
                }
                return false;
            }

        } catch (IllegalAccessException e) {
            log.error("Failed to compare resources for refresh", e);
            return true;
        }
    }
}
