package io.github.fyh.spring.config;

import io.github.fyh.core.distinct.DistributedDistinctManager;
import io.github.fyh.core.distinct.LocalDistinctManager;
import io.github.fyh.core.idgenerator.DistributedIdGenerator;
import io.github.fyh.core.parser.AnnotationParser;
import io.github.fyh.core.utils.RedissonUtils;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;


@Configuration
@EnableConfigurationProperties(FyhProperties.class)
public class FyhSchedulerAutoConfiguration {

    @Bean(name = "idDeduplicateScript")
    public String idDeduplicateScript() {
        return RedissonUtils.readLuaScript("lua/id_deduplicate.lua");
    }

    @Bean
    @ConditionalOnMissingBean
    public AnnotationParser annotationParser() {
        return new AnnotationParser();
    }

    @Bean
    @ConditionalOnMissingBean
    public DistributedIdGenerator distributedIdGenerator(FyhProperties properties) {
        DistributedIdGenerator generator = new DistributedIdGenerator();
        injectDependencies(generator, properties);
        return generator;
    }

    @Bean
    @ConditionalOnMissingBean
    public DistributedDistinctManager distributedDistinctManager(String idDeduplicateScript) {
        DistributedDistinctManager manager = new DistributedDistinctManager();
        injectDependencies(manager, idDeduplicateScript);
        return manager;
    }

    @Bean
    @ConditionalOnMissingBean
    public LocalDistinctManager localDistinctManager(FyhProperties properties) {
        LocalDistinctManager manager = new LocalDistinctManager();
        injectDependencies(manager, properties);
        return manager;
    }

    private void injectDependencies(DistributedIdGenerator generator, FyhProperties properties) {
        try {
            java.lang.reflect.Field propertiesField = DistributedIdGenerator.class.getDeclaredField("properties");
            propertiesField.setAccessible(true);
            propertiesField.set(generator, properties);
        } catch (Exception e) {
            throw new RuntimeException("Failed to inject dependencies into DistributedIdGenerator", e);
        }
    }

    private void injectDependencies(DistributedDistinctManager manager,
                                    String idDeduplicateScript) {
        try {
            java.lang.reflect.Field scriptField = DistributedDistinctManager.class.getDeclaredField("idDeduplicateScript");
            scriptField.setAccessible(true);
            scriptField.set(manager, idDeduplicateScript);
        } catch (Exception e) {
            throw new RuntimeException("Failed to inject dependencies into DistributedDistinctManager", e);
        }
    }

    private void injectDependencies(LocalDistinctManager manager, FyhProperties properties) {
        try {
            java.lang.reflect.Field propertiesField = LocalDistinctManager.class.getDeclaredField("properties");
            propertiesField.setAccessible(true);
            propertiesField.set(manager, properties);
        } catch (Exception e) {
            throw new RuntimeException("Failed to inject dependencies into LocalDistinctManager", e);
        }
    }
}
