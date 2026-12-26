import axios from 'axios';
import type {
  AiAuditView,
  AiPlanRecommendationView,
  AiTicketAssistView,
  ApiResponse,
  AuthTokenView,
  BillingAccountDto,
  BillingSummaryView,
  CommonCodeDto,
  ConsolidatedStatementRow,
  CqrsStatusView,
  DeadLetterEventView,
  NexusOrderChannel,
  OfferingSpec,
  OrderDetailView,
  OutboxEventView,
  PageResult,
  PartnerPolicy,
  PartnerSettlementRow,
  PartySnapshot,
  ProductSpec,
  ResourcePoolView,
  ServiceHealthView,
  TaskView,
  TicketView,
  UsageLedgerView,
  WiredFeasibilityView,
} from '../types/nexus';

let inMemoryAccessToken: string | null = null;
let unauthorizedHandler: (() => void) | null = null;

export const setAuthToken = (token: string | null): void => {
  inMemoryAccessToken = token;
};

export const setUnauthorizedHandler = (handler: (() => void) | null): void => {
  unauthorizedHandler = handler;
};

const client = axios.create({
  baseURL: '/api/v1',
  timeout: 10000,
});

client.interceptors.request.use((config) => {
  if (inMemoryAccessToken) {
    config.headers.Authorization = `Bearer ${inMemoryAccessToken}`;
  }
  return config;
});

client.interceptors.response.use(
  (response) => response,
  (error: unknown) => {
    if (axios.isAxiosError(error)) {
      const requestUrl = error.config?.url ?? '';
      if (
        error.response?.status === 401 &&
        !requestUrl.includes('/auth/login') &&
        inMemoryAccessToken !== null
      ) {
        inMemoryAccessToken = null;
        unauthorizedHandler?.();
      }
    }
    return Promise.reject(error);
  }
);

const unwrap = <T>(res: { data: ApiResponse<T> }): T => res.data.data;

export const extractErrorMessage = (error: unknown): string => {
  if (axios.isAxiosError(error)) {
    const status = error.response?.status;
    const serverMsg = error.response?.data?.message;
    const prefix = status ? `[HTTP ${status}] ` : '';
    if (typeof serverMsg === 'string' && serverMsg.length > 0) {
      return `${prefix}${serverMsg}`;
    }
    return `${prefix}${error.message}`;
  }
  return error instanceof Error ? error.message : '알 수 없는 오류가 발생했습니다.';
};

export const nexusApi = {
  login: (username: string, password: string) =>
    client.post<ApiResponse<AuthTokenView>>('/auth/login', { username, password }).then(unwrap),
  logout: () => client.post<ApiResponse<unknown>>('/auth/logout').then(unwrap),

  getTopology: () => client.get<ApiResponse<ServiceHealthView[]>>('/msa/topology').then(unwrap),

  getParties: (page = 0, size = 50) =>
    client.get<ApiResponse<PageResult<PartySnapshot>>>('/parties', { params: { page, size } }).then(unwrap),
  createParty: (payload: {
    partyType: string;
    partyName: string;
    identifierNo: string;
    phoneNumber: string;
    customerSegment?: string;
    monthlyDataGb?: number;
  }) => client.post<ApiResponse<PartySnapshot>>('/parties', payload).then(unwrap),
  updatePartyStatus: (partyId: number, status: string) =>
    client.patch<ApiResponse<PartySnapshot>>(`/parties/${partyId}/status`, { status }).then(unwrap),
  getBillingAccounts: (partyId: number) =>
    client.get<ApiResponse<BillingAccountDto[]>>(`/parties/${partyId}/accounts`).then(unwrap),
  createBillingAccount: (
    partyId: number,
    payload: { accountName: string; accountType: string; billingCycleDay: number; consolidated: boolean }
  ) => client.post<ApiResponse<BillingAccountDto>>(`/parties/${partyId}/accounts`, payload).then(unwrap),
  getAiPlanRecommendations: (partyId: number) =>
    client.get<ApiResponse<AiPlanRecommendationView>>(`/crm/parties/${partyId}/ai-recommendations`).then(unwrap),
  assistTicketWithAi: (ticketId: number) =>
    client.post<ApiResponse<AiTicketAssistView>>(`/crm/tickets/${ticketId}/ai-assist`).then(unwrap),
  getAiAudits: (page = 0, size = 20) =>
    client.get<ApiResponse<PageResult<AiAuditView>>>('/crm/ai-audits', { params: { page, size } }).then(unwrap),
  getSharedCodes: (codeGroup?: string) =>
    client.get<ApiResponse<CommonCodeDto[]>>('/shared-codes', { params: { codeGroup } }).then(unwrap),

  getProducts: (lineType?: string, page = 0, size = 50) =>
    client.get<ApiResponse<PageResult<ProductSpec>>>('/epc/products', { params: { lineType, page, size } }).then(unwrap),
  createProduct: (payload: Omit<ProductSpec, 'active' | 'productVersion' | 'components'>) =>
    client.post<ApiResponse<ProductSpec>>('/epc/products', payload).then(unwrap),
  publishProduct: (productCode: string) =>
    client.post<ApiResponse<ProductSpec>>(`/epc/products/${encodeURIComponent(productCode)}/publish`).then(unwrap),
  retireProduct: (productCode: string) =>
    client.post<ApiResponse<ProductSpec>>(`/epc/products/${encodeURIComponent(productCode)}/retire`).then(unwrap),
  addBundleComponent: (
    productCode: string,
    payload: { componentProductCode: string; sortOrder: number; required: boolean }
  ) =>
    client
      .post<ApiResponse<ProductSpec>>(`/epc/products/${encodeURIComponent(productCode)}/components`, payload)
      .then(unwrap),
  removeBundleComponent: (productCode: string, componentProductCode: string) =>
    client
      .delete<ApiResponse<ProductSpec>>(
        `/epc/products/${encodeURIComponent(productCode)}/components/${encodeURIComponent(componentProductCode)}`
      )
      .then(unwrap),
  getOfferings: (productCode?: string, page = 0, size = 50) =>
    client.get<ApiResponse<PageResult<OfferingSpec>>>('/offerings', { params: { productCode, page, size } }).then(unwrap),
  getPartners: (page = 0, size = 50) =>
    client.get<ApiResponse<PageResult<PartnerPolicy>>>('/partners', { params: { page, size } }).then(unwrap),

  getOrders: (page = 0, size = 50) =>
    client.get<ApiResponse<PageResult<OrderDetailView>>>('/orders', { params: { page, size } }).then(unwrap),
  checkWiredFeasibility: (installZip: string, cpeModelCode: string) =>
    client.get<ApiResponse<WiredFeasibilityView>>('/orders/wired-feasibility', {
      params: { installZip, cpeModelCode },
    }).then(unwrap),
  createOrder: (payload: {
    idempotencyKey: string;
    partyId: number;
    productCode: string;
    offeringCode: string | null;
    partnerCode: string | null;
    orderChannel: NexusOrderChannel;
    orderType: string;
    billingAccountId?: number | null;
    sourceOrderNo?: string | null;
    wiredSpec: {
      installZip: string;
      installAddress: string;
      preferredDate: string;
      cpeModelCode: string;
      lineCheckPass: boolean;
    } | null;
  }) => client.post<ApiResponse<OrderDetailView>>('/orders', payload).then(unwrap),
  cancelOrder: (orderNo: string, reasonOrMemo?: string) =>
    client.post<ApiResponse<OrderDetailView>>(`/orders/${orderNo}/cancel`, { reasonOrMemo }).then(unwrap),

  getResources: (page = 0, size = 50) =>
    client.get<ApiResponse<PageResult<ResourcePoolView>>>('/fulfillment/resources', { params: { page, size } }).then(unwrap),
  addResource: (payload: { resourceId: string; resourceType: string }) =>
    client.post<ApiResponse<ResourcePoolView>>('/fulfillment/resources', payload).then(unwrap),
  getTasks: (page = 0, size = 50) =>
    client.get<ApiResponse<PageResult<TaskView>>>('/fulfillment/tasks', { params: { page, size } }).then(unwrap),
  completeWiredTask: (taskId: number, reasonOrMemo?: string) =>
    client.post<ApiResponse<TaskView>>(`/fulfillment/tasks/${taskId}/complete`, { reasonOrMemo }).then(unwrap),
  failWiredTask: (taskId: number, reasonOrMemo?: string) =>
    client.post<ApiResponse<TaskView>>(`/fulfillment/tasks/${taskId}/fail`, { reasonOrMemo }).then(unwrap),

  getBillingCharges: (billingYm?: string, page = 0, size = 50) =>
    client.get<ApiResponse<PageResult<BillingSummaryView>>>('/billing/charges', { params: { billingYm, page, size } }).then(unwrap),
  updateChargeStatus: (chargeId: number, status: string) =>
    client.patch<ApiResponse<BillingSummaryView>>(`/billing/charges/${chargeId}/status`, { status }).then(unwrap),
  recordUsage: (payload: {
    usageId?: string;
    orderNo: string;
    partyId: number;
    billingAccountId?: number | null;
    metricType: 'AI_TOKEN' | 'SLICE_6G_GB' | 'MEDIA_VOD';
    quantity: number;
    billingYm?: string;
  }) => client.post<ApiResponse<UsageLedgerView>>('/billing/usage', payload).then(unwrap),
  getUsageLedger: (page = 0, size = 20) =>
    client.get<ApiResponse<PageResult<UsageLedgerView>>>('/billing/usage', { params: { page, size } }).then(unwrap),
  applyBundleDiscount: (payload: { partyId: number; orderNo: string; billingYm?: string }) =>
    client.post<ApiResponse<BillingSummaryView>>('/billing/bundle-discount', payload).then(unwrap),
  getConsolidatedStatements: (billingYm?: string, page = 0, size = 20) =>
    client
      .get<ApiResponse<PageResult<ConsolidatedStatementRow>>>('/billing/account-statements', {
        params: { billingYm, page, size },
      })
      .then(unwrap),
  getPartnerSettlements: (billingYm?: string, page = 0, size = 50) =>
    client.get<ApiResponse<PageResult<PartnerSettlementRow>>>('/billing/settlements', { params: { billingYm, page, size } }).then(unwrap),
  getBillingCqrsStatus: () => client.get<ApiResponse<CqrsStatusView>>('/billing/cqrs-status').then(unwrap),

  getTickets: (partyId?: number, page = 0, size = 50) =>
    client.get<ApiResponse<PageResult<TicketView>>>('/crm/tickets', { params: { partyId, page, size } }).then(unwrap),
  createTicket: (payload: {
    partyId: number;
    relatedOrderNo: string | null;
    category: string;
    summary: string;
  }) => client.post<ApiResponse<TicketView>>('/crm/tickets', payload).then(unwrap),
  updateTicketStatus: (ticketId: number, status: string) =>
    client.patch<ApiResponse<TicketView>>(`/crm/tickets/${ticketId}/status`, { status }).then(unwrap),

  getOutbox: (serviceKey: 'party-crm' | 'catalog' | 'order' | 'billing', page = 0, size = 20) =>
    client.get<ApiResponse<PageResult<OutboxEventView>>>(`/msa/${serviceKey}/messaging/outbox`, { params: { page, size } }).then(unwrap),
  replayOutbox: (serviceKey: 'party-crm' | 'catalog' | 'order' | 'billing', eventId: string) =>
    client.post<ApiResponse<OutboxEventView>>(`/msa/${serviceKey}/messaging/outbox/${eventId}/replay`).then(unwrap),
  getDlq: (serviceKey: 'party-crm' | 'catalog' | 'order' | 'billing', page = 0, size = 20) =>
    client.get<ApiResponse<PageResult<DeadLetterEventView>>>(`/msa/${serviceKey}/messaging/dlq`, { params: { page, size } }).then(unwrap),
  replayDlq: (serviceKey: 'party-crm' | 'catalog' | 'order' | 'billing', dlqId: number) =>
    client.post<ApiResponse<DeadLetterEventView>>(`/msa/${serviceKey}/messaging/dlq/${dlqId}/replay`).then(unwrap),
};
