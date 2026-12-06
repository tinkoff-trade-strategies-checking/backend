package ru.tinvest.trainer.sessions;

import java.util.UUID;

/** Внутреннее событие создания ручной сессии (публикуется в транзакции создания, используется для асинхронного пре-ворма). */
record SessionCreated(UUID sessionId) {}
