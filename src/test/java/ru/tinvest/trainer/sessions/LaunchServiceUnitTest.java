package ru.tinvest.trainer.sessions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import ru.tinvest.trainer.api.NotFoundException;
import ru.tinvest.trainer.identity.CurrentUser;
import ru.tinvest.trainer.marketdata.LaunchPlan;
import ru.tinvest.trainer.marketdata.LaunchPlanner;
import ru.tinvest.trainer.marketdata.LaunchRequest;
import ru.tinvest.trainer.marketdata.Papers;
import ru.tinvest.trainer.marketdata.PlannedPaper;
import ru.tinvest.trainer.marketdata.Regime;
import ru.tinvest.trainer.marketdata.Snapshot;
import ru.tinvest.trainer.marketdata.StartMode;
import ru.tinvest.trainer.marketdata.Timeframe;
import ru.tinvest.trainer.worker.WorkerTypes.CheckLevel;
import ru.tinvest.trainer.workshop.StrategyCatalog;
import ru.tinvest.trainer.workshop.StrategyVersionView;

/** Модульные тесты выбора и отключения фонового алгоритма при запуске ручной сессии. */
class LaunchServiceUnitTest {

    private static final UUID USER_ID = UUID.fromString("00000000-0000-4000-8000-000000000010");
    private static final UUID SESSION_ID = UUID.fromString("00000000-0000-4000-8000-000000000020");

    @Test
    void disabledComparisonSkipsAlgorithmLookupAndCreatesSessionWithoutAlgo() {
        LaunchPlanner planner = mock(LaunchPlanner.class);
        Sessions sessions = mock(Sessions.class);
        StrategyCatalog catalog = mock(StrategyCatalog.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        LaunchRequest req = randomRequest();
        LaunchPlan plan = samplePlan();

        when(currentUser.requireId()).thenReturn(USER_ID);
        when(planner.plan(req)).thenReturn(plan);
        when(sessions.create(eq(USER_ID), eq(StartMode.RANDOM), eq(20), eq(plan), isNull(), isNull()))
                .thenReturn(SESSION_ID);

        LaunchService service = new LaunchService(planner, sessions, catalog, currentUser);
        UUID staleAlgoId = UUID.randomUUID();
        UUID result = service.launch(req, false, staleAlgoId, null);

        assertThat(result).isEqualTo(SESSION_ID);
        verifyNoInteractions(catalog);
        verify(sessions).create(eq(USER_ID), eq(StartMode.RANDOM), eq(20), eq(plan), isNull(), isNull());
    }

    @Test
    void enabledComparisonWithNullIdUsesSystemDefaultAlgorithm() {
        LaunchPlanner planner = mock(LaunchPlanner.class);
        Sessions sessions = mock(Sessions.class);
        StrategyCatalog catalog = mock(StrategyCatalog.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        LaunchRequest req = randomRequest();
        LaunchPlan plan = samplePlan();
        StrategyVersionView systemAlgo =
                version(StrategyCatalog.SYSTEM_STRATEGY_ID, StrategyCatalog.SYSTEM_VERSION_ID, true);

        when(currentUser.requireId()).thenReturn(USER_ID);
        when(catalog.systemDefaultVersion()).thenReturn(systemAlgo);
        when(planner.plan(req)).thenReturn(plan);
        when(sessions.create(eq(USER_ID), eq(StartMode.RANDOM), eq(20), eq(plan), eq(systemAlgo), isNull()))
                .thenReturn(SESSION_ID);

        LaunchService service = new LaunchService(planner, sessions, catalog, currentUser);
        UUID result = service.launch(req, true, null, null);

        assertThat(result).isEqualTo(SESSION_ID);
        verify(catalog).systemDefaultVersion();
        verify(sessions).create(eq(USER_ID), eq(StartMode.RANDOM), eq(20), eq(plan), eq(systemAlgo), isNull());
    }

    @Test
    void enabledComparisonWithCustomIdResolvesLatestVersionOrThrowsNotFound() {
        LaunchPlanner planner = mock(LaunchPlanner.class);
        Sessions sessions = mock(Sessions.class);
        StrategyCatalog catalog = mock(StrategyCatalog.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        LaunchRequest req = randomRequest();
        LaunchPlan plan = samplePlan();
        UUID customId = UUID.randomUUID();
        StrategyVersionView customAlgo = version(customId, UUID.randomUUID(), false);

        when(currentUser.requireId()).thenReturn(USER_ID);
        when(catalog.findLatestVersion(customId, USER_ID)).thenReturn(Optional.of(customAlgo));
        when(planner.plan(req)).thenReturn(plan);
        when(sessions.create(eq(USER_ID), eq(StartMode.RANDOM), eq(20), eq(plan), eq(customAlgo), isNull()))
                .thenReturn(SESSION_ID);

        LaunchService service = new LaunchService(planner, sessions, catalog, currentUser);
        assertThat(service.launch(req, true, customId, null)).isEqualTo(SESSION_ID);

        UUID missingId = UUID.randomUUID();
        when(catalog.findLatestVersion(missingId, USER_ID)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.launch(req, true, missingId, null)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void createSessionRequestDefaultsCompareWithAlgorithmToTrue() {
        var omitted = new SessionsController.CreateSessionRequest(
                "human", 20, "1d", "calm", "random", null, 3, null, "500000.00", null, null, null);
        var explicitTrue = new SessionsController.CreateSessionRequest(
                "human", 20, "1d", "calm", "random", null, 3, null, "500000.00", null, true, null);
        var explicitFalse = new SessionsController.CreateSessionRequest(
                "human", 20, "1d", "calm", "random", null, 3, null, "500000.00", null, false, null);

        assertThat(omitted.compareWithAlgorithmEnabled()).isTrue();
        assertThat(explicitTrue.compareWithAlgorithmEnabled()).isTrue();
        assertThat(explicitFalse.compareWithAlgorithmEnabled()).isFalse();
    }

    private static LaunchRequest randomRequest() {
        return new LaunchRequest(
                20, Timeframe.D1, Regime.CALM, StartMode.RANDOM, null, 1, null, new BigDecimal("500000.00"));
    }

    private static LaunchPlan samplePlan() {
        Snapshot snap = new Snapshot(
                UUID.randomUUID(),
                UUID.randomUUID().toString(),
                OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC),
                "test",
                "sha256:test");
        return new LaunchPlan(
                snap,
                true,
                LocalDate.of(2024, 1, 10),
                LocalDate.of(2024, 2, 7),
                20,
                Regime.CALM,
                0.01,
                0.02,
                0.01,
                0.03,
                Timeframe.D1,
                20,
                List.of(new PlannedPaper(Papers.id("SBER"), "SBER", "Финансы", 10, new BigDecimal("0.01"), "Сбер")),
                new BigDecimal("500000.00"));
    }

    private static StrategyVersionView version(UUID strategyId, UUID versionId, boolean system) {
        return new StrategyVersionView(
                versionId,
                strategyId,
                system ? "Эталон платформы" : "Custom",
                "Author",
                USER_ID,
                "public",
                system,
                1,
                "rule \"a\" when true then buy 1 lots",
                "v1",
                CheckLevel.OK,
                "[]",
                "[]",
                OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC));
    }
}
