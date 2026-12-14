export interface ApiResponse<T> {
  success: boolean;
  code: string;
  message: string;
  data: T;
  timestamp: string;
}

export interface PageResult<T> {
  items: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface AuthTokenView {
  accessToken: string;
  tokenType: string;
  expiresInSeconds: number;
  username: string;
  displayName: string;
  roles: string[];
}

export interface WiredFeasibilityView {
  feasible: boolean;
  availableWiredPorts: number;
  reason: string;
}

export interface ServiceHealthView {
  serviceName: string;
  port: number;
  status: string;
  domains: string;
}

export interface PartySnapshot {
  partyId: number;
  partyType: string;
  partyName: string;
  maskedIdNo: string;
  maskedPhone: string;
  status: string;
  active: boolean;
  pseudonymKey?: string;
  customerSegment?: string;
  monthlyDataGb?: number;
}

export interface CommonCodeDto {
  codeGroup: string;
  codeValue: string;
  codeName: string;
  sortOrder: number;
}

export type NexusLineType =
  | 'WIRELESS'
  | 'WIRED'
  | 'BUNDLE'
  | 'MEDIA_IPTV'
  | 'AI_SUBSCRIPTION'
  | 'SLICE_6G';

export interface BundleComponentItem {
  componentProductCode: string;
  componentProductName?: string;
  lineType?: string;
  cfsSpecCode?: string;
  rfsSpecCode?: string;
  sortOrder: number;
  required: boolean;
}

export interface ProductSpec {
  productCode: string;
  productName: string;
  lineType: string;
  monthlyFee: number;
  cfsSpecCode: string;
  rfsSpecCode: string;
  active: boolean;
  entityBrand?: string;
  pricingModel?: string;
  unitPrice?: number;
  productVersion?: number;
  lifecycleStatus?: string;
  specAttributesJson?: string | null;
  components?: BundleComponentItem[];
}

export interface OfferingSpec {
  offeringCode: string;
  offeringName: string;
  targetProductCode: string;
  discountRate: number;
  validFrom: string;
  validTo: string;
}

export interface PartnerPolicy {
  partnerCode: string;
  partnerName: string;
  channelType: string;
  commissionRate: number;
}

export interface WiredDetailDto {
  installZip: string;
  maskedInstallAddress: string;
  preferredDate: string;
  cpeModelCode: string;
  lineCheckPass: boolean;
}

export type NexusOrderChannel = NexusLineType;

export interface ServiceOrderSummary {
  serviceOrderNo: string;
  cfsSpecCode: string;
  serviceStatus: string;
}

export interface OrderDetailView {
  orderNo: string;
  idempotencyKey: string;
  partyId: number;
  productCode: string;
  offeringCode: string | null;
  partnerCode: string | null;
  orderChannel: NexusOrderChannel;
  orderType: string;
  orderStatus: string;
  failureReason: string | null;
  serviceOrderNo: string | null;
  serviceStatus: string | null;
  wiredDetail: WiredDetailDto | null;
  billingAccountId?: number | null;
  sourceOrderNo?: string | null;
  serviceOrders?: ServiceOrderSummary[];
  allocatedResources?: string[];
  createdAt: string;
  updatedAt: string;
}

export interface ResourcePoolView {
  resourceId: string;
  resourceType: string;
  allocStatus: string;
  assignedOrderNo: string | null;
}

export interface TaskView {
  taskId: number;
  serviceOrderNo: string;
  fulfilmentType: string;
  resourceId: string | null;
  taskStatus: string;
  engineerMemo: string | null;
  updatedAt: string;
}

export interface BillingSummaryView {
  chargeId: number;
  partyId: number;
  partyName: string | null;
  maskedPhone: string | null;
  orderNo: string;
  chargeType: string;
  orderChannel: string | null;
  productCode: string | null;
  productName: string | null;
  partnerCode: string | null;
  partnerName: string | null;
  billingYm: string;
  baseAmount: number;
  discountAmount: number;
  proratedAmount: number;
  partnerCommission: number;
  chargeStatus: string;
  createdAt: string;
  billingAccountId?: number | null;
  entityBrand?: string | null;
}

export interface PartnerSettlementRow {
  partnerCode: string;
  partnerName: string;
  channelType: string;
  commissionRate: number;
  orderCount: number;
  totalProratedRevenue: number;
  totalCommissionAmount: number;
}

export interface CqrsStatusView {
  partyRefCount: number;
  productRefCount: number;
  offeringRefCount: number;
  partnerRefCount: number;
  orderRefCount: number;
}

export interface TicketView {
  ticketId: number;
  partyId: number;
  partyName: string;
  maskedPhone: string;
  relatedOrderNo: string | null;
  relatedOrderStatus: string | null;
  category: string;
  status: string;
  summary: string;
  createdAt: string;
}

export interface OutboxEventView {
  eventId: string;
  aggregateType: string;
  aggregateId: string;
  topicName: string;
  eventType: string;
  traceId: string | null;
  outboxStatus: string;
  retryCount: number;
  payloadPreview?: string;
  lastError: string | null;
  createdAt: string;
  publishedAt: string | null;
}

export interface DeadLetterEventView {
  dlqId: number;
  originalEventId: string;
  topicName: string;
  partitionKey: string;
  eventType: string;
  payloadPreview?: string;
  errorMessage: string;
  dlqStatus: string;
  createdAt: string;
  resolvedAt: string | null;
}

export interface BillingAccountDto {
  accountId: number;
  partyId: number;
  accountName: string;
  accountType: string;
  billingCycleDay: number;
  consolidated: boolean;
}

export interface AiPlanRecommendationItem {
  productCode: string;
  productName: string;
  offeringCode: string | null;
  estimatedMonthlySavings: number;
  confidenceScore: number;
  rationale: string;
}

export interface AiPlanRecommendationView {
  partyId: number;
  pseudonymKey: string;
  modelProvider: string;
  sanitizedContextSummary: string;
  recommendations: AiPlanRecommendationItem[];
}

export interface AiTicketAssistResult {
  executiveSummary: string;
  suggestedOfferingCode: string | null;
  retentionAction: string;
}

export interface AiTicketAssistView {
  ticketId: number;
  pseudonymKey: string;
  modelProvider: string;
  scrubbedSummary: string;
  assistResult: AiTicketAssistResult;
}

export interface AiAuditView {
  auditId: number;
  pseudonymKey: string;
  requestType: string;
  sanitizedContext: string;
  recommendedCodes: string;
  modelProvider: string;
  createdAt: string;
}

export interface UsageLedgerView {
  usageId: string;
  orderNo: string;
  partyId: number;
  billingAccountId: number | null;
  entityBrand: string;
  metricType: string;
  quantity: number;
  unitPrice: number;
  chargeAmount: number;
  billingYm: string;
  createdAt: string;
}

export interface ConsolidatedStatementRow {
  accountId: number;
  partyId: number;
  partyName: string;
  accountName: string;
  accountType: string;
  subscriptionTotal: number;
  usageTotal: number;
  grandTotal: number;
  itemCount: number;
}
