package ar.edu.utn.frc.tup.p4.assessment.stacklayer.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.support.ResourceRegion;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.ResourceRegionHttpMessageConverter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.lang.reflect.Type;
import java.util.List;

/** Enables resource regions in responses that may also contain a complete resource. */
@Configuration
public class StackLayerWebConfiguration implements WebMvcConfigurer {

    @Override
    public final void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
        converters.add(0, new ResourceRegionHttpMessageConverter() {
            @Override
            public boolean canWrite(Type type, Class<?> bodyClass, MediaType mediaType) {
                return bodyClass != null && ResourceRegion.class.isAssignableFrom(bodyClass)
                        ? super.canWrite(bodyClass, bodyClass, mediaType) : super.canWrite(type, bodyClass, mediaType);
            }
        });
    }
}
