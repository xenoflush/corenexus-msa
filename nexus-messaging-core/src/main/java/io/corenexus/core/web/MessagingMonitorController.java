package io.corenexus.core.web;

import io.corenexus.core.api.ApiResponse;
import io.corenexus.core.api.PageResult;
import io.corenexus.core.event.EventEnvelope;
import io.corenexus.core.exception.BusinessException;
import io.corenexus.core.exception.ErrorCode;
import io.corenexus.core.messaging.DeadLetterEvent;
import io.corenexus.core.messaging.DeadLetterEventRepository;
import io.corenexus.core.messaging.IdempotentEventExecutor;
import io.corenexus.core.messaging.InternalEventHandler;
import io.corenexus.core.messaging.OutboxEvent;
import io.corenexus.core.messaging.OutboxEventRepository;
import io.corenexus.core.messaging.OutboxRelayService;
import io.corenexus.core.security.InternalEventHmacSigner;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Shared messaging endpoints exposing HMAC-verified internal ingestion and sanitized Outbox/DLQ views.
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class MessagingMonitorController {

  private final OutboxEventRepository outboxRepository;
  private final DeadLetterEventRepository deadLetterRepository;
  private final OutboxRelayService outboxRelayService;
  private final IdempotentEventExecutor idempotentExecutor;
  private final ObjectProvider<InternalEventHandler> eventHandlerProvider;

  @PostMapping("/internal/events")
  public ApiResponse<Boolean> receiveInternalEvent(
      @RequestBody EventEnvelope envelope,
      HttpServletRequest request
  ) {
    String headerEventId = request.getHeader(InternalEventHmacSigner.HEADER_EVENT_ID);
    String headerTopic = request.getHeader(InternalEventHmacSigner.HEADER_TOPIC);
    if (headerEventId != null && !headerEventId.equals(envelope.eventId())) {
      throw new BusinessException(ErrorCode.UNAUTHORIZED, "내부 이벤트 헤더-본문 eventId가 일치하지 않습니다.");
    }
    if (headerTopic != null && !headerTopic.equals(envelope.topicName())) {
      throw new BusinessException(ErrorCode.UNAUTHORIZED, "내부 이벤트 헤더-본문 topicName이 일치하지 않습니다.");
    }
    InternalEventHandler handler = eventHandlerProvider.getIfAvailable();
    if (handler == null) {
      return ApiResponse.ok("구독 핸들러 없음", false);
    }
    try {
      boolean processed = idempotentExecutor.executeOnce(
          envelope, handler.consumerGroup(), handler::handleEvent);
      return ApiResponse.ok(processed);
    } catch (Exception ex) {
      idempotentExecutor.recordDeadLetter(envelope, ex.getMessage());
      throw ex;
    }
  }

  @GetMapping("/api/v1/messaging/outbox")
  public ApiResponse<PageResult<OutboxSummaryView>> listOutbox(
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size
  ) {
    Page<OutboxEvent> result = outboxRepository.findAllByOrderByCreatedAtDesc(PageResult.pageRequest(page, size));
    return ApiResponse.ok(PageResult.map(result, this::toOutboxSummary));
  }

  @PostMapping("/api/v1/messaging/outbox/{eventId}/replay")
  public ApiResponse<OutboxSummaryView> replayOutbox(@PathVariable String eventId) {
    OutboxEvent replayed = outboxRelayService.replayOutboxEvent(eventId);
    return ApiResponse.ok("Outbox 재전송을 실행했습니다.", toOutboxSummary(replayed));
  }

  @GetMapping("/api/v1/messaging/dlq")
  public ApiResponse<PageResult<DeadLetterSummaryView>> listDeadLetters(
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size
  ) {
    Page<DeadLetterEvent> result = deadLetterRepository.findAllByOrderByCreatedAtDesc(
        PageResult.pageRequest(page, size));
    return ApiResponse.ok(PageResult.map(result, this::toDeadLetterSummary));
  }

  @PostMapping("/api/v1/messaging/dlq/{dlqId}/replay")
  public ApiResponse<DeadLetterSummaryView> replayDeadLetter(@PathVariable Long dlqId) {
    InternalEventHandler handler = eventHandlerProvider.getIfAvailable();
    if (handler == null) {
      DeadLetterEvent dlq = deadLetterRepository.findById(dlqId)
          .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "DLQ 이벤트를 찾을 수 없습니다."));
      OutboxEvent replayed = outboxRelayService.replayOutboxEvent(dlq.getOriginalEventId());
      if ("PUBLISHED".equals(replayed.getOutboxStatus())) {
        dlq.markResolved();
        deadLetterRepository.save(dlq);
      }
      return ApiResponse.ok("Outbox DLQ 재전송을 처리했습니다.", toDeadLetterSummary(dlq));
    }
    DeadLetterEvent resolved = idempotentExecutor.replayDeadLetter(
        dlqId, handler::handleEvent, handler.consumerGroup());
    return ApiResponse.ok("DLQ 재처리가 완료되었습니다.", toDeadLetterSummary(resolved));
  }

  private OutboxSummaryView toOutboxSummary(OutboxEvent evt) {
    return new OutboxSummaryView(
        evt.getEventId(),
        evt.getAggregateType(),
        evt.getAggregateId(),
        evt.getTopicName(),
        evt.getEventType(),
        evt.getTraceId(),
        evt.getOutboxStatus(),
        evt.getRetryCount(),
        sanitizePreview(evt.getPayloadJson()),
        sanitizeError(evt.getLastError()),
        evt.getCreatedAt(),
        evt.getPublishedAt()
    );
  }

  private DeadLetterSummaryView toDeadLetterSummary(DeadLetterEvent dlq) {
    return new DeadLetterSummaryView(
        dlq.getDlqId(),
        dlq.getOriginalEventId(),
        dlq.getTopicName(),
        dlq.getPartitionKey(),
        dlq.getEventType(),
        sanitizePreview(dlq.getPayloadJson()),
        sanitizeError(dlq.getErrorMessage()),
        dlq.getDlqStatus(),
        dlq.getCreatedAt(),
        dlq.getResolvedAt()
    );
  }

  private String sanitizePreview(String rawJson) {
    if (rawJson == null || rawJson.isBlank()) {
      return "{}";
    }
    String masked = rawJson.replaceAll(
        "(\"\\w*(?:phone|Phone|idNo|IdNo|Address|address|pseudonym|Pseudonym|identifier|Identifier|resident|Resident|token|Token)\\w*\"\\s*:\\s*\")[^\"]*(\")",
        "$1***$2");
    return masked.length() > 120 ? masked.substring(0, 120) + "..." : masked;
  }

  private String sanitizeError(String rawError) {
    if (rawError == null || rawError.isBlank()) {
      return null;
    }
    String clean = rawError.replaceAll("([a-zA-Z0-9_]+\\.){2,}[A-Za-z0-9_$]+", "[internal]")
        .replace('\n', ' ')
        .replace('\r', ' ')
        .trim();
    return clean.length() > 160 ? clean.substring(0, 160) : clean;
  }

  public record OutboxSummaryView(
      String eventId,
      String aggregateType,
      String aggregateId,
      String topicName,
      String eventType,
      String traceId,
      String outboxStatus,
      int retryCount,
      String payloadPreview,
      String lastError,
      LocalDateTime createdAt,
      LocalDateTime publishedAt
  ) {}

  public record DeadLetterSummaryView(
      Long dlqId,
      String originalEventId,
      String topicName,
      String partitionKey,
      String eventType,
      String payloadPreview,
      String errorMessage,
      String dlqStatus,
      LocalDateTime createdAt,
      LocalDateTime resolvedAt
  ) {}
}
