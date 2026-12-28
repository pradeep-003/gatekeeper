package in.pradeep.gatekeeper.gateway.event;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import in.pradeep.gatekeeper.gateway.service.GatewayConfigurationLoader;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class ConfigurationEventConsumerTest {
    @Test
    void malformedEventIsNotWrittenToLogs() {
        var loader = mock(GatewayConfigurationLoader.class);
        var mapper = mock(ObjectMapper.class);
        when(mapper.readTree(anyString())).thenThrow(new IllegalArgumentException("parse failed"));
        var logger = (Logger) LoggerFactory.getLogger(ConfigurationEventConsumer.class);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        try {
            new ConfigurationEventConsumer(loader, mapper).configurationChanged("{sensitive-payload-marker}");
            verify(loader).refresh();
            assertFalse(appender.list.stream().anyMatch(event -> event.getFormattedMessage().contains("sensitive-payload-marker")));
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }
}
