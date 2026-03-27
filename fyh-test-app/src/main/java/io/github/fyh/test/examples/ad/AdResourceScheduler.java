package io.github.fyh.test.examples.ad;

import io.github.fyh.core.parser.AnnotationParser;
import io.github.fyh.core.scheduler.AbstractDualIndexScheduler;
import org.springframework.stereotype.Component;

@Component
public class AdResourceScheduler extends AbstractDualIndexScheduler<AdResource> {

    public AdResourceScheduler(AnnotationParser parser) {
        super(AdResource.class, parser);
    }

}