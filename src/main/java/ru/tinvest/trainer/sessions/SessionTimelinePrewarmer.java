package ru.tinvest.trainer.sessions;

import jakarta.annotation.PreDestroy;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadPoolExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import ru.tinvest.trainer.worker.SimulationWorkerClient;

/**
 * Асинхронный fire-and-forget пре-ворм таймлайна в Simulation Worker сразу после коммита создания сессии
 * ({@code POST /api/v1/sessions}). Не блокирует HTTP-ответ и прогревает {@code TimelineCache} ядра до первого
 * {@code GET /api/v1/sessions/{id}}.
 */
@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(name = "lab.session.prewarm-timeline", havingValue = "true", matchIfMissing = true)
class SessionTimelinePrewarmer {

    private static final Logger log = LoggerFactory.getLogger(SessionTimelinePrewarmer.class);

    private final Sessions sessions;
    private final SimulationWorkerClient worker;
    private final ThreadPoolTaskExecutor executor;

    SessionTimelinePrewarmer(Sessions sessions, SimulationWorkerClient worker) {
        this.sessions = sessions;
        this.worker = worker;
        this.executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(64);
        executor.setThreadNamePrefix("session-prewarm-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.DiscardPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(false);
        executor.initialize();
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onCreated(SessionCreated event) {
        executor.execute(() -> prewarm(event.sessionId()));
    }

    void prewarm(UUID sessionId) {
        sessions.findAny(sessionId).ifPresent(session -> {
            try {
                worker.replaySession(Arena.market(session), List.of(), 0L, false, false);
            } catch (RuntimeException e) {
                // в лог только идентификатор и тип исключения (INV-7: без данных слепой сессии)
                log.debug(
                        "Пре-ворм таймлайна сессии {} не удался: {}",
                        sessionId,
                        e.getClass().getSimpleName());
            }
        });
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();
    }
}
