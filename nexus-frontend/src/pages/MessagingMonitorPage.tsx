import React, { useState } from 'react';
import type { CqrsStatusView, DeadLetterEventView, OutboxEventView, ServiceHealthView } from '../types/nexus';
import { StatusBadge } from '../components/StatusBadge';
import { extractErrorMessage, nexusApi } from '../api/nexusApi';

type ServiceKey = 'party-crm' | 'catalog' | 'order' | 'billing';

interface MessagingMonitorPageProps {
  topology: ServiceHealthView[];
  cqrsStatus: CqrsStatusView | null;
  outboxByService: Record<ServiceKey, OutboxEventView[]>;
  dlqByService: Record<ServiceKey, DeadLetterEventView[]>;
  onReload: () => Promise<void>;
  onFeedback: (type: 'ok' | 'error', message: string) => void;
}

export const MessagingMonitorPage: React.FC<MessagingMonitorPageProps> = ({
  topology,
  cqrsStatus,
  outboxByService,
  dlqByService,
  onReload,
  onFeedback,
}) => {
  const [selectedService, setSelectedService] = useState<ServiceKey>('order');

  const handleReplayOutbox = async (svc: ServiceKey, eventId: string) => {
    try {
      await nexusApi.replayOutbox(svc, eventId);
      await onReload();
      onFeedback('ok', `Outbox(${eventId}) 재전송이 완료되었습니다.`);
    } catch (err) {
      onFeedback('error', extractErrorMessage(err));
    }
  };

  const handleReplayDlq = async (svc: ServiceKey, dlqId: number) => {
    try {
      await nexusApi.replayDlq(svc, dlqId);
      await onReload();
      onFeedback('ok', `DLQ(#${dlqId}) 재처리가 완료되었습니다.`);
    } catch (err) {
      onFeedback('error', extractErrorMessage(err));
    }
  };

  const currentOutbox = outboxByService[selectedService] ?? [];
  const currentDlq = dlqByService[selectedService] ?? [];

  return (
    <div>
      <div className="page-header">
        <h1>메시징 · Transactional Outbox · DLQ · CQRS 모니터</h1>
        <button type="button" className="btn btn-secondary" onClick={() => void onReload()}>
          새로고침
        </button>
      </div>

      <div className="card">
        <h3 style={{ marginTop: 0 }}>서비스 헬스 & Billing CQRS 동기화</h3>
        <div className="btn-row" style={{ marginBottom: 12 }}>
          {topology.map((t) => (
            <span key={t.serviceName} style={{ display: 'inline-flex', alignItems: 'center', gap: 6 }}>
              <code>{t.serviceName}</code>
              <StatusBadge status={t.status} />
            </span>
          ))}
        </div>
        {cqrsStatus && (
          <div className="kpi-sub">
            Billing 로컬 스냅샷: Party {cqrsStatus.partyRefCount}건 · Product {cqrsStatus.productRefCount}건 ·
            Offering {cqrsStatus.offeringRefCount}건 · Partner {cqrsStatus.partnerRefCount}건 · Order {cqrsStatus.orderRefCount}건
          </div>
        )}
      </div>

      <div className="card">
        <div className="page-header" style={{ marginBottom: 12 }}>
          <h3 style={{ margin: 0 }}>서비스별 Outbox 이벤트 원장</h3>
          <div className="btn-row">
            {(['order', 'catalog', 'party-crm', 'billing'] as ServiceKey[]).map((key) => (
              <button
                key={key}
                type="button"
                className={`btn ${selectedService === key ? 'btn-primary' : 'btn-secondary'}`}
                onClick={() => setSelectedService(key)}
              >
                {key}
              </button>
            ))}
          </div>
        </div>
        <div className="table-wrap">
          <table>
            <thead>
              <tr><th>Event ID</th><th>토픽</th><th>이벤트유형</th><th>Key</th><th>TraceID</th><th>상태</th><th>재시도</th><th>오류</th><th>재전송</th></tr>
            </thead>
            <tbody>
              {currentOutbox.map((evt) => (
                <tr key={evt.eventId}>
                  <td><code>{evt.eventId.slice(0, 8)}...</code></td>
                  <td><code>{evt.topicName}</code></td>
                  <td>{evt.eventType}</td>
                  <td><code>{evt.aggregateId}</code></td>
                  <td><code>{evt.traceId ?? '-'}</code></td>
                  <td><StatusBadge status={evt.outboxStatus} /></td>
                  <td>{evt.retryCount}</td>
                  <td>{evt.lastError ?? '-'}</td>
                  <td>
                    <button
                      type="button"
                      className="btn btn-secondary"
                      onClick={() => handleReplayOutbox(selectedService, evt.eventId)}
                    >
                      재전송
                    </button>
                  </td>
                </tr>
              ))}
              {currentOutbox.length === 0 && (
                <tr><td colSpan={9}>조회된 Outbox 이벤트가 없습니다.</td></tr>
              )}
            </tbody>
          </table>
        </div>
      </div>

      <div className="card">
        <h3 style={{ marginTop: 0 }}>Dead Letter Queue (DLQ) 적재 및 재처리</h3>
        <div className="table-wrap">
          <table>
            <thead>
              <tr><th>DLQ ID</th><th>원본 EventID</th><th>토픽</th><th>이벤트유형</th><th>상태</th><th>실패사유</th><th>재처리</th></tr>
            </thead>
            <tbody>
              {currentDlq.map((d) => (
                <tr key={d.dlqId}>
                  <td>#{d.dlqId}</td>
                  <td><code>{d.originalEventId.slice(0, 8)}...</code></td>
                  <td><code>{d.topicName}</code></td>
                  <td>{d.eventType}</td>
                  <td><StatusBadge status={d.dlqStatus} /></td>
                  <td>{d.errorMessage}</td>
                  <td>
                    {d.dlqStatus === 'OPEN' ? (
                      <button
                        type="button"
                        className="btn btn-primary"
                        onClick={() => handleReplayDlq(selectedService, d.dlqId)}
                      >
                        DLQ Replay
                      </button>
                    ) : '-'}
                  </td>
                </tr>
              ))}
              {currentDlq.length === 0 && (
                <tr><td colSpan={7}>DLQ 적재 내역이 없습니다.</td></tr>
              )}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
};
