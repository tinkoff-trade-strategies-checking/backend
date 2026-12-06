package ru.tinvest.trainer.sessions;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import ru.tinvest.trainer.marketdata.Papers;
import ru.tinvest.trainer.marketdata.Regime;
import ru.tinvest.trainer.marketdata.StartMode;
import ru.tinvest.trainer.marketdata.Timeframe;
import ru.tinvest.trainer.worker.SimulationWorkerClient;
import ru.tinvest.trainer.worker.WorkerTypes.Market;

/** Модульные тесты асинхронного пре-ворма таймлайна сессии после создания. */
class SessionTimelinePrewarmerUnitTest {

    @Test
    void prewarmReplaysStepZeroWithoutHistoryOrBlindView() {
        Sessions sessions = mock(Sessions.class);
        SimulationWorkerClient worker = mock(SimulationWorkerClient.class);
        UUID sessionId = UUID.randomUUID();
        SessionRecord record = sampleSession(sessionId);
        when(sessions.findAny(sessionId)).thenReturn(Optional.of(record));

        SessionTimelinePrewarmer prewarmer = new SessionTimelinePrewarmer(sessions, worker);
        try {
            prewarmer.prewarm(sessionId);
            verify(worker).replaySession(eq(Arena.market(record)), eq(List.of()), eq(0L), eq(false), eq(false));
        } finally {
            prewarmer.shutdown();
        }
    }

    @Test
    void prewarmSwallowsWorkerFailureAndSkipsMissingSession() {
        Sessions sessions = mock(Sessions.class);
        SimulationWorkerClient worker = mock(SimulationWorkerClient.class);
        UUID missingId = UUID.randomUUID();
        UUID failingId = UUID.randomUUID();
        when(sessions.findAny(missingId)).thenReturn(Optional.empty());
        when(sessions.findAny(failingId)).thenReturn(Optional.of(sampleSession(failingId)));
        when(worker.replaySession(any(Market.class), eq(List.of()), eq(0L), eq(false), eq(false)))
                .thenThrow(new RuntimeException("worker unavailable"));

        SessionTimelinePrewarmer prewarmer = new SessionTimelinePrewarmer(sessions, worker);
        try {
            prewarmer.prewarm(missingId);
            verifyNoInteractions(worker);
            prewarmer.prewarm(failingId);
            verify(worker).replaySession(any(Market.class), eq(List.of()), eq(0L), eq(false), eq(false));
        } finally {
            prewarmer.shutdown();
        }
    }

    private static SessionRecord sampleSession(UUID sessionId) {
        return new SessionRecord(
                sessionId,
                UUID.randomUUID(),
                true,
                "running",
                20,
                Timeframe.D1,
                Regime.CALM,
                StartMode.RANDOM,
                UUID.randomUUID(),
                UUID.randomUUID().toString(),
                LocalDate.of(2024, 1, 10),
                LocalDate.of(2024, 2, 7),
                20,
                20,
                0.01,
                0.02,
                0.01,
                0.03,
                new BigDecimal("500000.00"),
                OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC),
                0L,
                200,
                Sessions.DEFAULT_COSTS,
                List.of(new PaperRecord(0, Papers.id("SBER"), "SBER", "Финансы", 10L, new BigDecimal("0.01"), "Сбер")),
                null,
                Map.of(),
                null,
                false);
    }
}
