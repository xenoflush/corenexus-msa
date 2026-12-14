import React, { useState } from 'react';
import type { ResourcePoolView, TaskView } from '../types/nexus';
import { StatusBadge } from '../components/StatusBadge';
import { extractErrorMessage, nexusApi } from '../api/nexusApi';

interface FulfillmentMonitorPageProps {
  resources: ResourcePoolView[];
  tasks: TaskView[];
  onReload: () => Promise<void>;
  onFeedback: (type: 'ok' | 'error', message: string) => void;
}

export const FulfillmentMonitorPage: React.FC<FulfillmentMonitorPageProps> = ({
  resources,
  tasks,
  onReload,
  onFeedback,
}) => {
  const [resourceId, setResourceId] = useState('');
  const [resourceType, setResourceType] = useState('MSISDN');

  const handleAddResource = async (e: React.FormEvent) => {
    e.preventDefault();
    try {
      await nexusApi.addResource({ resourceId: resourceId.trim(), resourceType });
      setResourceId('');
      await onReload();
      onFeedback('ok', '네트워크 자원이 풀에 추가되었습니다.');
    } catch (err) {
      onFeedback('error', extractErrorMessage(err));
    }
  };

  const handleCompleteTask = async (taskId: number) => {
    try {
      await nexusApi.completeWiredTask(taskId, '현장 개통 및 광신호 확인 완료');
      await onReload();
      onFeedback('ok', `개통 작업(#${taskId}) 완료 및 Billing 과금 이벤트가 발행되었습니다.`);
    } catch (err) {
      onFeedback('error', extractErrorMessage(err));
    }
  };

  const handleFailTask = async (taskId: number) => {
    try {
      await nexusApi.failWiredTask(taskId, '건물 단자함 포트 부족으로 현장 개통 불가');
      await onReload();
      onFeedback('ok', `개통 실패 처리 및 예약 자원 원복(#${taskId})이 완료되었습니다.`);
    } catch (err) {
      onFeedback('error', extractErrorMessage(err));
    }
  };

  return (
    <div>
      <div className="page-header">
        <h1>Resource Order 풀 · Resource & Fulfilment_유선</h1>
      </div>

      <div className="card">
        <h3 style={{ marginTop: 0 }}>개통 작업 큐</h3>
        <div className="table-wrap">
          <table>
            <thead>
              <tr><th>작업ID</th><th>서비스오더</th><th>유형</th><th>자원</th><th>상태</th><th>메모</th><th>현장 처리</th></tr>
            </thead>
            <tbody>
              {tasks.map((t) => (
                <tr key={t.taskId}>
                  <td>#{t.taskId}</td>
                  <td><code>{t.serviceOrderNo}</code></td>
                  <td>{t.fulfilmentType}</td>
                  <td><code>{t.resourceId ?? '-'}</code></td>
                  <td><StatusBadge status={t.taskStatus} /></td>
                  <td>{t.engineerMemo ?? '-'}</td>
                  <td>
                    {t.taskStatus === 'ALLOCATED' ? (
                      <div className="btn-row">
                        <button type="button" className="btn btn-success" onClick={() => handleCompleteTask(t.taskId)}>완료</button>
                        <button type="button" className="btn btn-danger" onClick={() => handleFailTask(t.taskId)}>실패(원복)</button>
                      </div>
                    ) : '-'}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>

      <div className="card">
        <h3 style={{ marginTop: 0 }}>네트워크 자원 풀</h3>
        <form onSubmit={handleAddResource} style={{ marginBottom: 14 }}>
          <div className="form-grid">
            <div className="field"><label>신규 자원 ID</label><input value={resourceId} onChange={(e) => setResourceId(e.target.value)} required /></div>
            <div className="field">
              <label>유형</label>
              <select value={resourceType} onChange={(e) => setResourceType(e.target.value)}>
                <option value="MSISDN">MSISDN</option>
                <option value="USIM">USIM</option>
                <option value="WIRED_PORT">WIRED_PORT</option>
                <option value="CPE_MODEM">CPE_MODEM</option>
                <option value="MEDIA_STB">MEDIA_STB</option>
                <option value="SLICE_6G_ID">SLICE_6G_ID</option>
                <option value="AI_ENTITLEMENT_KEY">AI_ENTITLEMENT_KEY</option>
              </select>
            </div>
          </div>
          <button type="submit" className="btn btn-primary">자원 등록</button>
        </form>
        <div className="table-wrap">
          <table>
            <thead><tr><th>자원ID</th><th>유형</th><th>상태</th><th>점유 주문</th></tr></thead>
            <tbody>
              {resources.map((r) => (
                <tr key={r.resourceId}>
                  <td><code>{r.resourceId}</code></td>
                  <td>{r.resourceType}</td>
                  <td><StatusBadge status={r.allocStatus} /></td>
                  <td><code>{r.assignedOrderNo ?? '-'}</code></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
};
