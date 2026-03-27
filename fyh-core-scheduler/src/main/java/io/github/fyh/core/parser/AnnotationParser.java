package io.github.fyh.core.parser;

import io.github.fyh.annotation.*;
import io.github.fyh.core.filter.FilterType;
import io.github.fyh.core.metadata.ResourceMetadata;
import lombok.extern.slf4j.Slf4j;

import java.lang.reflect.Field;

/**
 * Parse annotations on entity classes to generate metadata
 */
@Slf4j
public class AnnotationParser {

    public ResourceMetadata parseMetadata(Class<?> clazz) {
        FyhResource fyhResource = clazz.getAnnotation(FyhResource.class);
        if (fyhResource == null) {
            throw new IllegalArgumentException(
                    "Class " + clazz.getName() + " must be annotated with @FyhResource");
        }

        ResourceMetadata metadata = new ResourceMetadata(clazz);

        for (Field field : clazz.getDeclaredFields()) {
            field.setAccessible(true);

            // Deduplication key
            if (field.isAnnotationPresent(FyhDistinctKey.class)) {
                metadata.setDistinctKeyField(field);
                log.debug("Found @FyhDistinctKey field: {}", field.getName());
            }

            // Equality dimension
            if (field.isAnnotationPresent(FyhEq.class)) {
                FyhEq annotation = field.getAnnotation(FyhEq.class);
                if (annotation.index()) {
                    metadata.addEqDimension(annotation.dimension(), field, FilterType.EQ);
                    log.debug("Found @FyhEq dimension [{}]: {}", annotation.dimension(), field.getName());
                }
            }

            // Range dimension
            if (field.isAnnotationPresent(FyhRange.class)) {
                FyhRange annotation = field.getAnnotation(FyhRange.class);
                metadata.addRangeDimension(annotation.dimension(), field, annotation.type());
                log.debug("Found @FyhRange dimension [{}]: {}", annotation.dimension(), field.getName());
            }

            // Tokenize dimension
            if (field.isAnnotationPresent(FyhTokenize.class)) {
                FyhTokenize annotation = field.getAnnotation(FyhTokenize.class);
                metadata.addTokenizeDimension(
                        annotation.dimension(),
                        field,
                        annotation.delimiter(),
                        annotation.trim()
                );
                log.debug("Found @FyhTokenize dimension [{}]: {}", annotation.dimension(), field.getName());
            }

            // Refresh check fields
            if (field.isAnnotationPresent(FyhRefresh.class)) {
                log.debug("Found @FyhRefresh field: {} (will be checked for changes)", field.getName());
            }
        }

        // Log refresh fields count
        Field[] refreshFields = metadata.getRefreshFields();
        if (refreshFields != null && refreshFields.length > 0) {
            log.info("Parsed {} @FyhRefresh fields for class: {}", refreshFields.length, clazz.getSimpleName());
        } else {
            log.info("No @FyhRefresh fields found for class: {}, will use default refresh logic", clazz.getSimpleName());
        }

        return metadata;
    }

}
