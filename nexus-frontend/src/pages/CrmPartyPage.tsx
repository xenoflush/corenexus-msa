import React, { useCallback, useEffect, useState } from 'react';
import type {
  AiAuditView,
  AiPlanRecommendationView,
  AiTicketAssistView,
  BillingAccountDto,
  CommonCodeDto,
  OrderDetailView,
  PartySnapshot,
  TicketView,
} from '../types/nexus';
import { formatWon, StatusBadge } from '../components/StatusBadge';
import { extractErrorMessage, nexusApi } from '../api/nexusApi';

interface CrmPartyPageProps {
  parties: PartySnapshot[];
  sharedCodes: CommonCodeDto[];
  orders: OrderDetailView[];
  tickets: TicketView[];
  onReload: () => Promise<void>;
  onFeedback: (type: 'ok' | 'error', message: string) => void;
}

export const CrmPartyPage: React.FC<CrmPartyPageProps> = ({
  parties,
  sharedCodes,
  orders,
  tickets,
  onReload,
  onFeedback,
}) => {
  const [partyType, setPartyType] = useState('INDIVIDUAL');
  const [partyName, setPartyName] = useState('');
  const [identifierNo, setIdentifierNo] = useState('');
  const [phoneNumber, setPhoneNumber] = useState('');
  const [customerSegment, setCustomerSegment] = useState('GENERAL');
  const [monthlyDataGb, setMonthlyDataGb] = useState('35');

  const [selectedPartyId, setSelectedPartyId] = useState('');
  const [billingAccounts, setBillingAccounts] = useState<BillingAccountDto[]>([]);
  const [accountName, setAccountName] = useState('가족 유무선 결합 청구계정');
  const [accountType, setAccountType] = useState('FAMILY_BUNDLE');
  const [billingCycleDay, setBillingCycleDay] = useState('15');
  const [consolidated, setConsolidated] = useState(true);

  const [aiPlanView, setAiPlanView] = useState<AiPlanRecommendationView | null>(null);
  const [aiTicketView, setAiTicketView] = useState<AiTicketAssistView | null>(null);
  const [aiAudits, setAiAudits] = useState<AiAuditView[]>([]);

  const loadAiAudits = useCallback(async () => {
    try {
      const page = await nexusApi.getAiAudits(0, 20);
      setAiAudits(page.items);
    } catch {
      setAiAudits([]);
    }
  }, []);

  useEffect(() => {
    void loadAiAudits();
  }, [loadAiAudits]);

  const [ticketPartyId, setTicketPartyId] = useState('');
  const [relatedOrderNo, setRelatedOrderNo] = useState('');
  const [category, setCategory] = useState('INQUIRY');
  const [summary, setSummary] = useState('');

  useEffect(() => {
    if (!ticketPartyId && parties.length > 0) {
      setTicketPartyId(String(parties[0].partyId));
    }
    if (!selectedPartyId && parties.length > 0) {
      setSelectedPartyId(String(parties[0].partyId));
    }
  }, [parties, ticketPartyId, selectedPartyId]);

  useEffect(() => {
    if (!selectedPartyId) {
      return;
    }
    nexusApi
      .getBillingAccounts(Number(selectedPartyId))
      .then(setBillingAccounts)
      .catch(() => setBillingAccounts([]));
  }, [selectedPartyId]);

  const handleCreateParty = async (e: React.FormEvent) => {
    e.preventDefault();
    try {
      await nexusApi.createParty({
        partyType,
        partyName,
        identifierNo,
        phoneNumber,
        customerSegment,
        monthlyDataGb: Number(monthlyDataGb),
      });
      setPartyName('');
      setIdentifierNo('');
      setPhoneNumber('');
      await onReload();
      onFeedback('ok', '고객 등록 및 PartyUpserted Outbox 이벤트가 발행되었습니다.');
    } catch (err) {
      onFeedback('error', extractErrorMessage(err));
    }
  };

  const handleCreateAccount = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!selectedPartyId) {
      return;
    }
    try {
      await nexusApi.createBillingAccount(Number(selectedPartyId), {
        accountName: accountName.trim(),
        accountType,
        billingCycleDay: Number(billingCycleDay),
        consolidated,
      });
      const updated = await nexusApi.getBillingAccounts(Number(selectedPartyId));
      setBillingAccounts(updated);
      onFeedback('ok', '통합 청구계정 등록 및 Billing CQRS 동기화 이벤트가 발행되었습니다.');
    } catch (err) {
      onFeedback('error', extractErrorMessage(err));
    }
  };

  const handleRunAiRecommendation = async (partyId: number) => {
    try {
      const result = await nexusApi.getAiPlanRecommendations(partyId);
      setAiPlanView(result);
      await loadAiAudits();
      onFeedback('ok', `가명키(${result.pseudonymKey}) 기반 비식별 AI 요금 추천이 완료되었습니다.`);
    } catch (err) {
      onFeedback('error', extractErrorMessage(err));
    }
  };

  const handleRunAiTicketAssist = async (ticketId: number) => {
    try {
      const result = await nexusApi.assistTicketWithAi(ticketId);
      setAiTicketView(result);
      await loadAiAudits();
      onFeedback('ok', `티켓(#${ticketId}) 비식별 AI 상담·리텐션 분석이 완료되었습니다.`);
    } catch (err) {
      onFeedback('error', extractErrorMessage(err));
    }
  };

  const handleTogglePartyStatus = async (party: PartySnapshot) => {
    const nextStatus = party.status === 'ACTIVE' ? 'SUSPENDED' : 'ACTIVE';
    try {
      await nexusApi.updatePartyStatus(party.partyId, nextStatus);
      await onReload();
      onFeedback('ok', `${party.partyName} 상태가 ${nextStatus}로 변경되었습니다.`);
    } catch (err) {
      onFeedback('error', extractErrorMessage(err));
    }
  };

  const handleCreateTicket = async (e: React.FormEvent) => {
    e.preventDefault();
    try {
      await nexusApi.createTicket({
        partyId: Number(ticketPartyId),
        relatedOrderNo: relatedOrderNo || null,
        category,
        summary,
      });
      setSummary('');
      await onReload();
      onFeedback('ok', 'CRM 상담 티켓이 등록되었습니다.');
    } catch (err) {
      onFeedback('error', extractErrorMessage(err));
    }
  };

  const handleAdvanceTicket = async (ticketId: number, status: string) => {
    try {
      await nexusApi.updateTicketStatus(ticketId, status);
      await onReload();
      onFeedback('ok', `티켓(#${ticketId}) 상태가 ${status}로 변경되었습니다.`);
    } catch (err) {
      onFeedback('error', extractErrorMessage(err));
    }
  };

  return (
    <div>
      <div className="page-header">
        <h1>Party-CRM Service (8081): 고객 · 통합계정 · 하이브리드 Cloud AI 비식별 어시스트</h1>
      </div>

      <div className="card">
        <h3 style={{ marginTop: 0 }}>고객(Party) 등록 및 상태 관리</h3>
        <form onSubmit={handleCreateParty} style={{ marginBottom: 14 }}>
          <div className="form-grid">
            <div className="field">
              <label>고객유형</label>
              <select value={partyType} onChange={(e) => setPartyType(e.target.value)}>
                <option value="INDIVIDUAL">INDIVIDUAL</option>
                <option value="ORGANIZATION">ORGANIZATION</option>
              </select>
            </div>
            <div className="field"><label>고객명</label><input value={partyName} onChange={(e) => setPartyName(e.target.value)} required /></div>
            <div className="field"><label>식별번호</label><input value={identifierNo} onChange={(e) => setIdentifierNo(e.target.value)} required /></div>
            <div className="field"><label>연락처</label><input value={phoneNumber} onChange={(e) => setPhoneNumber(e.target.value)} required /></div>
            <div className="field">
              <label>세그먼트</label>
              <select value={customerSegment} onChange={(e) => setCustomerSegment(e.target.value)}>
                <option value="GENERAL">GENERAL</option>
                <option value="VIP_FAMILY">VIP_FAMILY</option>
                <option value="YOUTH_DATA">YOUTH_DATA</option>
                <option value="B2B_ENTERPRISE">B2B_ENTERPRISE</option>
              </select>
            </div>
            <div className="field">
              <label>월 데이터 사용(GB)</label>
              <input type="number" min="0" max="5000" value={monthlyDataGb} onChange={(e) => setMonthlyDataGb(e.target.value)} />
            </div>
          </div>
          <button type="submit" className="btn btn-primary">고객 등록</button>
        </form>
        <div className="table-wrap">
          <table>
            <thead><tr><th>ID</th><th>가명키(AI용)</th><th>세그먼트</th><th>고객명</th><th>식별값</th><th>연락처</th><th>상태</th><th>제어 · AI추천</th></tr></thead>
            <tbody>
              {parties.map((p) => (
                <tr key={p.partyId}>
                  <td>#{p.partyId}</td>
                  <td><code>{p.pseudonymKey ?? '-'}</code></td>
                  <td>{p.customerSegment ?? 'GENERAL'} ({p.monthlyDataGb ?? 0}GB)</td>
                  <td>{p.partyName}</td>
                  <td><code>{p.maskedIdNo}</code></td>
                  <td><code>{p.maskedPhone}</code></td>
                  <td><StatusBadge status={p.status} /></td>
                  <td>
                    <div className="btn-row">
                      <button type="button" className="btn btn-secondary" onClick={() => handleTogglePartyStatus(p)}>
                        {p.status === 'ACTIVE' ? '정지 전환' : '정상 복구'}
                      </button>
                      <button type="button" className="btn btn-primary" onClick={() => handleRunAiRecommendation(p.partyId)}>
                        Cloud AI 추천
                      </button>
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>

      {aiPlanView && (
        <div className="card" style={{ borderLeft: '4px solid #2563eb' }}>
          <h3 style={{ marginTop: 0 }}>
            비식별 클라우드 AI 요금제 추천 결과 ({aiPlanView.modelProvider})
          </h3>
          <p>
            가명키: <code>{aiPlanView.pseudonymKey}</code> · 전달 비식별 컨텍스트:{' '}
            <code>{aiPlanView.sanitizedContextSummary}</code>
          </p>
          <div className="table-wrap">
            <table>
              <thead><tr><th>추천상품</th><th>오퍼링</th><th>예상 월절감</th><th>신뢰도</th><th>근거</th></tr></thead>
              <tbody>
                {aiPlanView.recommendations.map((rec) => (
                  <tr key={rec.productCode}>
                    <td><code>{rec.productCode}</code> ({rec.productName})</td>
                    <td><code>{rec.offeringCode ?? '-'}</code></td>
                    <td>{formatWon(rec.estimatedMonthlySavings)}</td>
                    <td>{Math.round(rec.confidenceScore * 100)}%</td>
                    <td>{rec.rationale}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}

      <div className="card">
        <h3 style={{ marginTop: 0 }}>고객 통합 청구계정 (개인 / 가족결합 / B2B 법인)</h3>
        <form onSubmit={handleCreateAccount} style={{ marginBottom: 14 }}>
          <div className="form-grid">
            <div className="field">
              <label>대상 고객</label>
              <select value={selectedPartyId} onChange={(e) => setSelectedPartyId(e.target.value)} required>
                {parties.map((p) => (
                  <option key={p.partyId} value={p.partyId}>{p.partyName} (#{p.partyId})</option>
                ))}
              </select>
            </div>
            <div className="field"><label>청구계정명</label><input value={accountName} onChange={(e) => setAccountName(e.target.value)} required /></div>
            <div className="field">
              <label>계정유형</label>
              <select value={accountType} onChange={(e) => setAccountType(e.target.value)}>
                <option value="PERSONAL">PERSONAL</option>
                <option value="FAMILY_BUNDLE">FAMILY_BUNDLE</option>
                <option value="B2B_CORP">B2B_CORP</option>
              </select>
            </div>
            <div className="field"><label>청구기준일</label><input type="number" min="1" max="28" value={billingCycleDay} onChange={(e) => setBillingCycleDay(e.target.value)} /></div>
            <div className="field">
              <label>합산청구 여부</label>
              <select value={consolidated ? 'Y' : 'N'} onChange={(e) => setConsolidated(e.target.value === 'Y')}>
                <option value="Y">Y (통합 합산)</option>
                <option value="N">N (개별 분리)</option>
              </select>
            </div>
          </div>
          <button type="submit" className="btn btn-primary">청구계정 생성</button>
        </form>
        <div className="table-wrap">
          <table>
            <thead><tr><th>계정ID</th><th>계정명</th><th>유형</th><th>청구일</th><th>통합합산</th></tr></thead>
            <tbody>
              {billingAccounts.map((a) => (
                <tr key={a.accountId}>
                  <td>#{a.accountId}</td>
                  <td>{a.accountName}</td>
                  <td><code>{a.accountType}</code></td>
                  <td>매월 {a.billingCycleDay}일</td>
                  <td>{a.consolidated ? 'Y' : 'N'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>

      <div className="card">
        <h3 style={{ marginTop: 0 }}>CRM 상담 티켓 (CQRS 주문 동기화 · AI Zero-PII 리텐션 어시스트)</h3>
        <form onSubmit={handleCreateTicket} style={{ marginBottom: 14 }}>
          <div className="form-grid">
            <div className="field">
              <label>고객</label>
              <select value={ticketPartyId} onChange={(e) => setTicketPartyId(e.target.value)} required>
                {parties.map((p) => (<option key={p.partyId} value={p.partyId}>{p.partyName}</option>))}
              </select>
            </div>
            <div className="field">
              <label>연계주문</label>
              <select value={relatedOrderNo} onChange={(e) => setRelatedOrderNo(e.target.value)}>
                <option value="">없음</option>
                {orders.map((o) => (<option key={o.orderNo} value={o.orderNo}>{o.orderNo}</option>))}
              </select>
            </div>
            <div className="field">
              <label>유형</label>
              <select value={category} onChange={(e) => setCategory(e.target.value)}>
                <option value="INQUIRY">INQUIRY</option>
                <option value="COMPLAINT">COMPLAINT</option>
                <option value="RETENTION">RETENTION</option>
              </select>
            </div>
            <div className="field"><label>내용</label><input value={summary} onChange={(e) => setSummary(e.target.value)} required /></div>
          </div>
          <button type="submit" className="btn btn-primary">티켓 등록</button>
        </form>
        {aiTicketView && (
          <div className="card" style={{ background: '#eff6ff', marginBottom: 14 }}>
            <h4 style={{ marginTop: 0 }}>AI 상담 어시스트 결과 (티켓 #{aiTicketView.ticketId} · {aiTicketView.modelProvider})</h4>
            <p>가명키: <code>{aiTicketView.pseudonymKey}</code> · 비식별 마스킹 원문: <code>{aiTicketView.scrubbedSummary}</code></p>
            <p>요약: {aiTicketView.assistResult.executiveSummary}</p>
            <p>권고 오퍼링: <code>{aiTicketView.assistResult.suggestedOfferingCode ?? '-'}</code> · 리텐션 액션: {aiTicketView.assistResult.retentionAction}</p>
          </div>
        )}
        <div className="table-wrap">
          <table>
            <thead><tr><th>ID</th><th>고객(연락처)</th><th>연계주문</th><th>CQRS주문상태</th><th>유형</th><th>티켓상태</th><th>내용</th><th>진행 · AI</th></tr></thead>
            <tbody>
              {tickets.map((t) => (
                <tr key={t.ticketId}>
                  <td>#{t.ticketId}</td>
                  <td>{t.partyName} ({t.maskedPhone})</td>
                  <td><code>{t.relatedOrderNo ?? '-'}</code></td>
                  <td>{t.relatedOrderStatus ? <StatusBadge status={t.relatedOrderStatus} /> : '-'}</td>
                  <td>{t.category}</td>
                  <td><StatusBadge status={t.status} /></td>
                  <td>{t.summary}</td>
                  <td>
                    <div className="btn-row">
                      {t.status === 'OPEN' && <button type="button" className="btn btn-secondary" onClick={() => handleAdvanceTicket(t.ticketId, 'IN_PROGRESS')}>처리시작</button>}
                      {t.status === 'IN_PROGRESS' && <button type="button" className="btn btn-success" onClick={() => handleAdvanceTicket(t.ticketId, 'RESOLVED')}>해결완료</button>}
                      {t.status === 'RESOLVED' && <button type="button" className="btn btn-primary" onClick={() => handleAdvanceTicket(t.ticketId, 'CLOSED')}>종결</button>}
                      <button type="button" className="btn btn-secondary" onClick={() => handleRunAiTicketAssist(t.ticketId)}>AI 어시스트</button>
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>

      <div className="card">
        <div className="page-header" style={{ marginBottom: 12 }}>
          <h3 style={{ margin: 0 }}>Zero-PII 클라우드 AI 감사 원장</h3>
          <button type="button" className="btn btn-secondary" onClick={() => void loadAiAudits()}>
            감사 로그 새로고침
          </button>
        </div>
        <div className="table-wrap">
          <table>
            <thead>
              <tr><th>ID</th><th>가명키</th><th>요청유형</th><th>AI공급자</th><th>추천코드</th><th>비식별 컨텍스트</th><th>일시</th></tr>
            </thead>
            <tbody>
              {aiAudits.length === 0 ? (
                <tr><td colSpan={7}>표시할 AI 감사 기록이 없습니다 (AGENT / ADMIN 권한 필요).</td></tr>
              ) : (
                aiAudits.map((audit) => (
                  <tr key={audit.auditId}>
                    <td>#{audit.auditId}</td>
                    <td><code>{audit.pseudonymKey}</code></td>
                    <td><code>{audit.requestType}</code></td>
                    <td>{audit.modelProvider}</td>
                    <td><code>{audit.recommendedCodes || '-'}</code></td>
                    <td><code>{audit.sanitizedContext}</code></td>
                    <td>{audit.createdAt}</td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </div>

      <div className="card">
        <h3 style={{ marginTop: 0 }}>Shared Biz. Service 공통코드</h3>
        <div className="table-wrap">
          <table>
            <thead><tr><th>그룹</th><th>코드</th><th>명칭</th><th>순서</th></tr></thead>
            <tbody>
              {sharedCodes.map((c) => (
                <tr key={`${c.codeGroup}-${c.codeValue}`}>
                  <td><code>{c.codeGroup}</code></td>
                  <td><code>{c.codeValue}</code></td>
                  <td>{c.codeName}</td>
                  <td>{c.sortOrder}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
};
