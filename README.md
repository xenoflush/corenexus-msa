# CoreNexus — Next-Gen BSS/OSS MSA & Event-Driven Platform

> 유무선 통신·IPTV·AI 구독·6G B2B 슬라이싱의 청약·개통·통합과금·CRM을 Bounded-Context MSA, Transactional Outbox, Dual-Mode 메시징(로컬 HTTP+HMAC / Apache Kafka KRaft), Zero-Trust 보안, On-Prem Zero-PII 하이브리드 AI 경계로 구현한 차세대 BSS/OSS 플랫폼입니다.

<p align="left">
  <img src="https://img.shields.io/badge/Java-17-007396?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java 17" />
  <img src="https://img.shields.io/badge/Spring_Boot-3.3.3-6DB33F?style=for-the-badge&logo=springboot&logoColor=white" alt="Spring Boot 3.3.3" />
  <img src="https://img.shields.io/badge/Spring_Cloud-2023.0.3-6DB33F?style=for-the-badge&logo=spring&logoColor=white" alt="Spring Cloud 2023.0.3" />
  <img src="https://img.shields.io/badge/React-18.3-61DAFB?style=for-the-badge&logo=react&logoColor=black" alt="React 18" />
  <img src="https://img.shields.io/badge/TypeScript-5.6-3178C6?style=for-the-badge&logo=typescript&logoColor=white" alt="TypeScript 5.6" />
  <img src="https://img.shields.io/badge/Apache_Kafka-3.7_KRaft-231F20?style=for-the-badge&logo=apachekafka&logoColor=white" alt="Kafka 3.7" />
  <img src="https://img.shields.io/badge/PostgreSQL-16-4169E1?style=for-the-badge&logo=postgresql&logoColor=white" alt="PostgreSQL 16" />
  <img src="https://img.shields.io/badge/Redis-7-DC382D?style=for-the-badge&logo=redis&logoColor=white" alt="Redis 7" />
</p>

---

## 목차

1. [프로젝트 소개](#프로젝트-소개)
2. [Stacks & 실행환경](#stacks--실행환경)
3. [아키텍쳐 & 서비스 토폴로지](#아키텍쳐--서비스-토폴로지)
4. [API 명세서](#api-명세서)
5. [ERD · Bounded-Context 데이터 모델](#erd--bounded-context-데이터-모델)
6. [주요 기능](#주요-기능)
7. [기술적 의사결정](#기술적-의사결정)
8. [성능·동시성 최적화](#성능동시성-최적화)
9. [트러블슈팅](#트러블슈팅)
10. [실행 방법 · 테스트](#실행-방법--테스트)

---

## 프로젝트 소개

기존 모놀리식 레거시 BSS 구조에서는 신규 구독 상품(AI 에이전트, 6G 네트워크 슬라이싱)이나 유무선+IPTV 결합 상품을 빠르게 출시하고, 대용량 트래픽 속에서도 장애 전파·중복 과금·개인정보 유출 없이 안정적으로 처리하는 데 한계가 있습니다.

CoreNexus는 11개 통신 BSS/OSS 핵심 도메인을 4개의 독립 마이크로서비스(`Party-CRM`, `Catalog`, `Order-Fulfillment`, `Billing`)와 API Gateway, 공통 메시징 코어(`nexus-messaging-core`), React 운영 콘솔(`nexus-frontend`)로 분리해 다음을 달성합니다.

- DB 분리 및 Cross-DB JOIN 제거: 서비스별 전용 DB(로컬 H2 / 운영 PostgreSQL 4대)를 소유하고 CQRS Read Model로 조회 결합도를 제거합니다.
- 유실·중복 없는 비동기 정합성: Transactional Outbox + 원자적 멱등 컨슈머 + DLQ 적재/재처리를 전 서비스에 공통 적용했습니다.
- 장애 격리 및 보상 트랜잭션: Resilience4j CircuitBreaker + Bulkhead + Stale Caffeine 폴백, 당일 취소 보상 Saga, 다중 자원 All-or-Nothing 롤백을 구현했습니다.
- Zero-Trust & Hybrid Zero-PII 경계: Stateless JWT RBAC(로그아웃 JTI 블랙리스트·계정 5회 실패 잠금·도메인별 `GET` 최소 권한 분리) + 내부 HTTP/Kafka 컨슈머 HMAC-SHA256 서명 및 헤더-본문 바인딩 검증 + Billing 교차 고객 BOLA 차단과 함께, AI 추천/상담 시 온프레미스 경계에서 실명·연락처·주민번호를 차단/스크러빙한 가명 토큰(`ANON-*`)만 전달합니다.

---

## Stacks & 실행환경

### Stacks

| 영역 | 기술 스택 |
| :--- | :--- |
| Backend | Java 17, Spring Boot 3.3.3, Spring Cloud Gateway 2023.0.3, Spring Security (JJWT 0.12.5, BCrypt), Spring Data JPA, MyBatis 3.0.3, Resilience4j, Caffeine |
| Messaging & Tracing | Apache Kafka 3.7.1 (KRaft), Transactional Outbox + Dual-Mode (HTTP+HMAC / Kafka), Micrometer Tracing + Brave + Zipkin |
| Database | PostgreSQL 16 (`docker` 프로필), H2 Database PostgreSQL Mode (`local` 프로필), Redis 7 (Token Bucket Rate Limiter) |
| Frontend | React 18.3, TypeScript 5.6, Vite 5.4, Axios, Lucide React |
| Test & Docs | JUnit 5, Spring MockMvc / WebTestClient, EmbeddedKafka, OpenAPI / Swagger UI (SpringDoc 2.6.0), PowerShell E2E/Load QA, GitHub Actions CI |

### 실행환경

```text
JDK 17 (Toolchain)
Spring Boot 3.3.3 / Spring Cloud 2023.0.3
Node.js + Vite 5.4 (React 18 / TypeScript 5.6)
Docker Compose (Kafka KRaft 3.7.1 · PostgreSQL 16 x4 · Redis 7 · Zipkin · Kafka UI)
```

---

## 아키텍쳐 & 서비스 토폴로지

| 모듈 | 포트 | 소유 도메인 및 핵심 역할 |
| :--- | :---: | :--- |
| `nexus-messaging-core` | - | EventEnvelope, Transactional Outbox/Relay, Idempotent Consumer, DLQ, Zero-Trust JWT/HMAC, `KafkaEventSignatureVerifier`, 도메인별 `GET` RBAC, Legacy BSS Cutover Port |
| `nexus-gateway` | `8080` | Spring Cloud Gateway, JWT 발급·로그아웃 JTI 블랙리스트(Caffeine/Redis)·5회 실패 계정 잠금(`429`), Token Bucket Rate Limiter, HSTS 헤더, CircuitBreaker Fallback, 토폴로지 헬스 프로브 |
| `nexus-service-party-crm` | `8081` | Party & Shared Biz. Service, 통합 청구계정, CRM 상담 티켓(`OrderConvertedPayload` 동기화), `crm_order_ref` CQRS, Zero-PII Hybrid AI 어드바이저(HTTPS/SSRF 차단·로컬 폴백) & 감사 원장 |
| `nexus-service-catalog` | `8082` | EPC (무선·유선·IPTV·AI·6G·결합 1:N), Draft/Publish/Retire 배포 및 구성품 해제, Marketing & Offering, Partner 정책 |
| `nexus-service-order-fulfillment` | `8083` | Product Order (무/유선·결합 1:N·원스톱 전환·`RETIRED` 차단), `billingAccountId` 이벤트 전파, Service Order, Resource Pool, Fulfilment, All-or-Nothing 롤백 & 보상 Saga |
| `nexus-service-billing` | `8084` | Billing 일할·할인·교차할인(취소/전환 회선 제외)·수수료, BOLA 차단, `billingAccountId` 정확 귀속, AI/6G 종량 원장, 통합 청구계정 합산 MyBatis 리포트, Kafka HMAC Consumer |
| `nexus-frontend` | `5173` | React 18 + TypeScript + Vite 통합 운영 포털 (JWT 로그인/로그아웃·`401` 만료 인터셉터, AI 감사 원장, 상품 판매종료/결합 구성품 관리 포함 7개 콘솔) |

<details>
<summary>열기 — 하이브리드 Dual-Mode 아키텍처 다이어그램 (Mermaid)</summary>
<div markdown="1">

```mermaid
flowchart LR
  UI["React Console (5173)"] --> GW["Nexus Gateway (8080) - JWT / RateLimit / CB"]
  GW --> PCRM["Party-CRM (8081)"]
  GW --> CAT["Catalog (8082)"]
  GW --> ORD["Order-Fulfillment (8083)"]
  GW --> BIL["Billing (8084)"]

  ORD -. "HTTP + Service JWT (Resilience4j + Caffeine)" .-> PCRM
  ORD -. "HTTP + Service JWT (Resilience4j + Caffeine)" .-> CAT

  PCRM -- "Outbox -> HTTP+HMAC or Kafka" --> BUS["Event Bus (nexus.party / catalog / order / usage.events)"]
  CAT -- "Outbox -> Event Bus" --> BUS
  ORD -- "Outbox -> Event Bus" --> BUS
  BUS --> PCRM
  BUS --> ORD
  BUS --> BIL

  PCRM -- "Zero-PII Pseudonym ANON-*" --> AI["AI Advisor Adapter (Local Rule / Public Cloud LLM)"]
  ORD -. "Strangler Fig CutoverMode" .-> BSS["Legacy BSS Sync Port"]
```

</div>
</details>

---

## API 명세서

각 마이크로서비스 기동 후 Swagger UI에서도 전체 스펙을 확인할 수 있습니다. (`local` 프로필 허용, `docker`/`prod`/`staging` Strict 프로필은 `ROLE_ADMIN` 인증 필수)
- Party-CRM: `http://localhost:8081/swagger-ui.html`
- Catalog: `http://localhost:8082/swagger-ui.html`
- Order-Fulfillment: `http://localhost:8083/swagger-ui.html`
- Billing: `http://localhost:8084/swagger-ui.html`

<details>
<summary>열기 — Gateway 통합 엔드포인트 및 권한 정책 요약</summary>
<div markdown="1">

| 도메인 | Method | URI (Gateway :8080 기준) | 설명 | 필요 권한 |
| :--- | :---: | :--- | :--- | :--- |
| 인증 / 관제 | `POST` | `/api/v1/auth/login` | 사용자 로그인 및 JWT Access Token 발급 (5회 연속 실패 시 5분 잠금 `429`) | Public (Rate Limited) |
| 인증 / 관제 | `POST` | `/api/v1/auth/logout` | 현재 Bearer JWT의 `jti`를 블랙리스트(Caffeine/Redis)에 등록해 즉시 폐기 | Bearer Token |
| 인증 / 관제 | `GET` | `/api/v1/auth/me` | 현재 JWT 주체 및 역할 조회 | Bearer Token |
| 인증 / 관제 | `GET` | `/api/v1/msa/topology` | Gateway 및 4개 서비스 실시간 헬스 프로브 | Public / Monitor |
| Party-CRM | `GET / POST` | `/api/v1/parties`, `/api/v1/parties/{partyId}/accounts` | 고객 마스터 및 통합 청구계정 조회/생성 | GET: `AGENT`, `ADMIN`, `SERVICE` / POST: `AGENT`, `ADMIN` |
| Party-CRM | `GET / POST` | `/api/v1/crm/parties/{partyId}/ai-recommendations`, `/api/v1/crm/tickets/{ticketId}/ai-assist`, `/api/v1/crm/ai-audits` | 가명 토큰(`ANON-*`) 기반 Zero-PII AI 추천·상담 어시스트 및 감사 원장 조회 | `AGENT`, `ADMIN` |
| Party-CRM | `GET / POST / PATCH` | `/api/v1/crm/tickets`, `/api/v1/shared-codes` | 상담 티켓(CQRS 주문상태 동기화) 및 공통코드 조회 | `tickets` GET: `AGENT`, `ADMIN`, `SERVICE` / POST·PATCH: `AGENT`, `ADMIN` |
| Catalog | `GET / POST / DELETE` | `/api/v1/epc/products`, `/components[/{comp}]`, `/publish`, `/retire` | 6대 회선 EPC 등록, 1:N 결합 매핑/해제, 즉시 배포 및 판매종료(`RETIRED`) | GET: 전 역할 / POST·DELETE: `ADMIN` |
| Catalog | `GET / POST` | `/api/v1/offerings`, `/api/v1/offerings/{offeringCode}/evaluate`, `/api/v1/partners` | 프로모션 할인 적용 평가 및 파트너 수수료 정책 | GET: 전 역할 / POST: `ADMIN` |
| Order / Fulfill | `GET / POST` | `/api/v1/orders`, `/api/v1/orders/wired-feasibility`, `/api/v1/orders/{orderNo}/cancel` | 무/유선·BUNDLE 1:N·원스톱 전환 청약, 선로 실조회, 당일 취소 보상 Saga | GET: 전 역할 / POST: `AGENT`, `ADMIN` |
| Order / Fulfill | `GET / POST` | `/api/v1/fulfillment/resources`, `/api/v1/fulfillment/tasks/{taskId}/complete\|fail` | 7종 자원 풀 조회/등록, 현장 개통 완료 및 실패 자원 원복 | GET: `ENGINEER`, `AGENT`, `ADMIN`, `SERVICE` / POST: `ENGINEER`, `ADMIN` |
| Billing | `GET / PATCH` | `/api/v1/billing/charges`, `/api/v1/billing/charges/{chargeId}/status` | 초기·할인·전환·보상 과금 원장 조회 및 청구/수납 전이 | GET: `BILLING_ADMIN`, `ADMIN`, `SERVICE` / PATCH: `BILLING_ADMIN`, `ADMIN` |
| Billing | `GET / POST` | `/api/v1/billing/usage`, `/api/v1/billing/bundle-discount`, `/api/v1/billing/account-statements` | AI/6G 종량 과금 산정(BOLA 검증), 2회선+ 교차할인, 통합 청구계정 월별 합산 리포트 | GET: `BILLING_ADMIN`, `ADMIN`, `SERVICE` / POST: `BILLING_ADMIN`, `ADMIN` |
| Outbox / DLQ | `GET / POST` | `/api/v1/msa/{service}/messaging/outbox\|dlq[/replay]` | 서비스별 Outbox·DLQ 현황 조회 및 수동 재처리(Replay) | GET: 전 업무역할 / POST(Replay): `ADMIN` |

</div>
</details>

---

## ERD · Bounded-Context 데이터 모델

각 서비스는 독립 스키마를 소유하며, 타 서비스 데이터는 동기 REST(CircuitBreaker 보호) 또는 Outbox 이벤트를 통해 복제된 로컬 CQRS Read Model(`*_ref`)로만 참조합니다.

<details>
<summary>열기 — 서비스별 테이블 구조 및 Bounded-Context ERD (Mermaid)</summary>
<div markdown="1">

```mermaid
erDiagram
  PARTY ||--o{ BILLING_ACCOUNT : owns
  PARTY ||--o{ CRM_TICKET : opens
  CRM_ORDER_REF ||--o{ CRM_TICKET : "CQRS status"
  PARTY ||--o{ AI_RECOMMENDATION_AUDIT : "ANON-* key"

  EPC_PRODUCT ||--o{ EPC_BUNDLE_COMPONENT : "1:N bundle"
  EPC_PRODUCT ||--o{ MARKETING_OFFERING : targets

  PRODUCT_ORDER ||--o| WIRED_ORDER_DETAIL : has
  PRODUCT_ORDER ||--|{ SERVICE_ORDER : decomposes
  SERVICE_ORDER ||--|{ RESOURCE_FULFILMENT_TASK : executes
  NETWORK_RESOURCE_POOL ||--o{ RESOURCE_FULFILMENT_TASK : allocates

  BILLING_ACCOUNT_REF ||--o{ BILLING_CHARGE : consolidates
  BILLING_ACCOUNT_REF ||--o{ BILLING_USAGE_LEDGER : meters
  BILLING_ORDER_REF ||--o{ BILLING_CHARGE : "CQRS order"
  BILLING_PARTY_REF ||--o{ BILLING_CHARGE : "CQRS party"
  BILLING_PARTNER_REF ||--o{ BILLING_ORDER_REF : "CQRS partner"
```

- `nexus_party_crm`: `party`, `billing_account`, `ai_recommendation_audit`, `shared_common_code`, `crm_ticket`, `crm_order_ref` + Outbox/Processed/DLQ 테이블
- `nexus_catalog`: `epc_product`, `epc_bundle_component`, `marketing_offering`, `partner_policy` + Outbox/Processed/DLQ 테이블
- `nexus_order`: `product_order`, `wired_order_detail`, `service_order`, `network_resource_pool`, `resource_fulfilment_task` + Outbox/Processed/DLQ 테이블
- `nexus_billing`: `billing_charge`, `billing_usage_ledger`, `billing_account_ref`, `billing_party_ref`, `billing_product_ref`, `billing_offering_ref`, `billing_partner_ref`, `billing_order_ref` + Outbox/Processed/DLQ 테이블

</div>
</details>

---

## 주요 기능

- 6대 라인업 EPC 카탈로그 & 1:N 결합 배포·판매종료: `WIRELESS`, `WIRED`, `BUNDLE`, `MEDIA_IPTV`, `AI_SUBSCRIPTION`, `SLICE_6G` 상품과 다중 브랜드(`MOBILE_BRAND`, `WIRELINE_MEDIA_BRAND`, `B2B_LINK_BRAND`)를 관리하며, `DRAFT -> PUBLISHED -> RETIRED` 상태 전이 시 `ProductPublishedPayload` Outbox 이벤트를 발행해 주문 서비스의 Caffeine 캐시를 즉시 무효화하고 `RETIRED` 상품 주문을 차단합니다. 결합 구성품(`BUNDLE`) 추가/제거도 지원합니다.
- 1:N 결합 분해 개통 & All-or-Nothing 자원 롤백: `BUNDLE` 청약 시 구성품별 다중 `ServiceOrder`를 생성하고, `WIRED_PORT`, `MSISDN`, `USIM`, `MEDIA_STB`, `SLICE_6G_ID`, `AI_ENTITLEMENT_KEY` 중 후순위 자원이 소진되면 앞서 점유한 자원을 모두 즉시 회수합니다.
- 자원 승계 변경 & 무중단 원스톱 전환: `CHANGE` 주문은 기존 자원을 신규 주문으로 승계하고, `ONE_STOP_CONVERSION`은 신규 망 자원을 먼저 확보한 뒤에만 구자원을 회수하고 원주문을 `CONVERTED`로 전이합니다(`Party-CRM`의 `crm_order_ref`까지 동기화).
- 하이브리드 Cloud Zero-PII AI 어시스트: `PiiScrubbingSanitizer`가 온프레미스 내부에서 실명·휴대전화·주민등록번호를 탐지·치환해 차단한 뒤, 가명 토큰(`ANON-*`)과 비식별 지표만 `AiAdvisorPort`(`LocalRuleBasedAiAdvisorAdapter` / `PublicCloudAiAdvisorAdapter`)로 전달하고 감사 로그(`ai_recommendation_audit`)를 남깁니다. 외부 클라우드 어댑터는 HTTPS 강제, SSRF 메타데이터 호스트 차단, `userinfo` 거부, 선택적 Bearer API 키(`NEXUS_CLOUD_AI_API_KEY`), 장애 시 로컬 규칙 폴백을 수행합니다.
- 통합 청구계정 및 AI/6G 종량 과금: `OrderSnapshotPayload`/`ServiceActivatedPayload`로 `billingAccountId`를 정확히 전파해 2번 이상 지정 청구계정 단위로 구독 정액(`billing_charge`), AI·6G 종량 과금(`billing_usage_ledger`), 취소·전환 회선을 제외한 2회선 이상 결합 교차할인(`-6,000원`), 전환 상계 정산, 취소 음수 조정 전표를 통합 산정합니다. `recordUsageCharge`/`applyBundleCrossDiscount`는 교차 고객 BOLA(`FORBIDDEN`)를 차단합니다.
- Zero-Trust 인증·메시징 보안 강화: 서버 측 로그아웃 JTI 블랙리스트(`local` Caffeine / `docker` Redis `nexus:jwt:revoked:`), 계정별 5회 연속 실패 잠금(5분, `429`), HSTS 헤더, 도메인별 `GET` 최소 권한 RBAC, Strict 프로필 Swagger `ROLE_ADMIN` 제한, [KafkaEventSignatureVerifier.java](nexus-messaging-core/src/main/java/io/corenexus/core/messaging/KafkaEventSignatureVerifier.java) 기반 Kafka 컨슈머 HMAC 검증, `/internal/events` 헤더-본문 바인딩 교차 검증을 적용했습니다.
- Strangler Fig 레거시 전환 브리지: `LegacyBssSyncPort`와 `nexus.migration.cutover-mode` 설정으로 레거시 BSS 시스템과의 병행 전환(Shadow/Active) 경로를 제공합니다.

---

## 기술적 의사결정

<details>
<summary>열기 — 아키텍처·보안·인프라 핵심 의사결정 비교</summary>
<div markdown="1">

| 분류 | 선택한 기술 / 패턴 | 비교 및 선택 이유 |
| :--- | :--- | :--- |
| 데이터 일관성 | Transactional Outbox + Idempotent Consumer + DLQ | 2PC(분산 트랜잭션)는 가용성 저하와 락 경합을 유발하므로 로컬 트랜잭션에 `outbox_event`를 함께 저장해 원자성을 확보하고, 수신 측은 `processed_event`로 멱등 처리 및 3회 재시도 후 DLQ로 격리합니다. |
| 메시징 추상화 | Dual-Mode (`local` HTTP+HMAC / `docker` Kafka KRaft) | 로컬 개발 시 Docker/Kafka 없이도 IntelliJ `AllInOneNexusMsa`만으로 전체 MSA 이벤트 흐름을 검증하고, 컨테이너 환경에서는 Kafka `acks=all` + `enable.idempotence=true` + Manual Ack로 전환할 수 있도록 `EventDispatchTransport`로 추상화했습니다. |
| 서비스 간 조회 | Bounded-Context + CQRS Read Model (`*_ref`) | `Billing`과 `Party-CRM`이 타 서비스 DB를 직접 JOIN하면 장애 결합이 발생하므로, 이벤트를 구독해 로컬 스냅샷 테이블에 투영하고 MyBatis 리포트를 단일 DB 조회로 처리합니다. |
| 장애 전파 방지 | Resilience4j CircuitBreaker + Bulkhead + Stale Caffeine Cache | `Order-Fulfillment`의 상품 검증은 60초 Fresh / 10분 Stale Bounded Caffeine 캐시와 `@Bulkhead`를 결합해 Catalog 장애 시에도 기조회 상품의 주문을 지속할 수 있습니다. |
| 인증 / 내부통신 | Stateless JWT RBAC + JTI 블랙리스트 + HMAC-SHA256 (HTTP/Kafka) | 외부 요청은 Gateway와 각 서비스에서 2중으로 도메인별 최소 권한 JWT(`AGENT`, `ENGINEER`, `BILLING_ADMIN`, `ADMIN`)를 검증하고 로그아웃 시 `jti`를 Caffeine/Redis 블랙리스트로 즉시 폐기하며 5회 연속 실패 시 계정을 5분 잠급니다. 내부 `/internal/events`와 Kafka 컨슈머는 타임스탬프 허용 오차(±60초), HMAC-SHA256 서명, 헤더-본문(`eventId`/`topicName`) 일치까지 검증합니다. |
| AI 프라이버시 | On-Premise Zero-PII Sanitizer + 가명키(`ANON-*`) + SSRF 가드 | 고객 원시 식별정보는 온프레미스 DB에만 머물고 AI 어드바이저는 가명키와 세그먼트·마스킹 요약만 수신합니다. [PublicCloudAiAdvisorAdapter.java](nexus-service-party-crm/src/main/java/io/corenexus/partycrm/ai/PublicCloudAiAdvisorAdapter.java)는 HTTPS 강제, 메타데이터/링크로컬 IP SSRF 차단, 장애 시 로컬 규칙 폴백을 수행합니다. |

</div>
</details>

---

## 성능·동시성 최적화

<details>
<summary>1. 주문 트랜잭션 내 원격 HTTP 제거 — DB 커넥션 고갈 방지</summary>
<div markdown="1">

- 문제: `createOrder()` 전체에 `@Transactional`이 걸려 있으면 원격 `Party-CRM` / `Catalog` HTTP 호출 시간(최대 수 초) 동안 DB 커넥션 풀(HikariCP)이 점유됩니다.
- 해결: [OrderFulfillmentService.java](nexus-service-order-fulfillment/src/main/java/io/corenexus/orderfulfill/service/OrderFulfillmentService.java)에서 원격 조회를 Bounded Executor 기반 `CompletableFuture.allOf` 병렬 호출로 트랜잭션 밖에서 먼저 완료한 뒤, 실제 저장·자원할당·Outbox 적재만 `TransactionTemplate` 초단기 트랜잭션으로 실행합니다.

```java
RemoteValidationContext validation = executeParallelRemoteValidations(
    command.partyId(), command.productCode(), command.orderChannel(), offeringCode, partnerCode);
validateWiredInstallSpecIfRequired(command, validation.product());
return transactionTemplate.execute(status ->
    persistOrderAndOutbox(command, validation.party(), validation.product(), offeringCode, partnerCode, sourceOrderNo));
```

</div>
</details>

<details>
<summary>2. Outbox AOP 자기호출 분리 및 비트랜잭션 릴레이</summary>
<div markdown="1">

- 해결: [OutboxRelayService.java](nexus-messaging-core/src/main/java/io/corenexus/core/messaging/OutboxRelayService.java)와 `OutboxStateCoordinator` 빈을 분리해 `claimForProcessing`(`REQUIRES_NEW`) -> 네트워크 전송(트랜잭션 없음) -> `markPublished` / `recordFailureAndDeadLetter`(`REQUIRES_NEW`) 3단계로 나눴습니다. 네트워크 타임아웃이 발생해도 DB 트랜잭션이 열려 있지 않으며, 실패 사유 역시 롤백되지 않고 영속화됩니다.

```java
Optional<EventEnvelope> claimed = stateCoordinator.claimForProcessing(eventId, instanceId);
if (claimed.isEmpty()) { ... }
try {
  dispatchTransport.dispatch(claimed.get());
  return stateCoordinator.markPublished(eventId);
} catch (Exception ex) {
  return stateCoordinator.recordFailureAndDeadLetter(eventId, sanitizeError(ex.getMessage()));
}
```

</div>
</details>

<details>
<summary>3. Lock-Free 자원 선점 & 원자적 멱등 클레임</summary>
<div markdown="1">

- 자원 할당: 프로파일별로 [PostgresSkipLockedResourceClaimStrategy.java](nexus-service-order-fulfillment/src/main/java/io/corenexus/orderfulfill/service/PostgresSkipLockedResourceClaimStrategy.java)(`FOR UPDATE SKIP LOCKED LIMIT 1`)와 `LocalCasResourceClaimStrategy`(Top-10 제한 조건부 UPDATE CAS)로 분기해 5개 스레드 이상 동시 개통 요청에서도 중복 점유나 데드락을 방지합니다.
- 멱등성 선점: `ProcessedEventClaimer`를 256-스트라이프 `ReentrantLock` + `saveAndFlush`(로컬 H2) 및 `INSERT ... ON CONFLICT DO NOTHING`(PostgreSQL)로 분리해 동시 10개 스레드 중복 이벤트 유입 시에도 정확히 1회만 비즈니스 로직을 실행합니다.

</div>
</details>

<details>
<summary>4. 통합 청구계정 명세의 카테시안 팬아웃(Cartesian Fan-Out) 제거</summary>
<div markdown="1">

- 문제: `billing_account_ref`에 `billing_charge`(N건)와 `billing_usage_ledger`(M건)를 단순 `LEFT JOIN`하면 N x M 조인 팽창으로 청구 금액이 부풀려집니다.
- 해결: [BillingSettlementMapper.xml](nexus-service-billing/src/main/resources/mapper/BillingSettlementMapper.xml)의 `selectConsolidatedAccountStatements`에서 정액 과금과 종량 원장을 각각 `GROUP BY billing_account_id` 사전 집계 서브쿼리로 축소한 뒤 1:1 조인해 정확한 합산 금액과 `PageResult` 페이징을 보장합니다.

</div>
</details>

---

## 트러블슈팅

<details>
<summary>1. BUNDLE 1:N 분해 시 단건 조회 예외(IncorrectResultSize) 및 다중 자원 부분 누수</summary>
<div markdown="1">

- [문제 상황 & 원인]
  - 기존에는 `ProductOrder` 1건당 `ServiceOrder` 1건만 매핑되어 `findByProductOrderNo()` 단건 쿼리로 조회했습니다. 4단계에서 `BUNDLE` 주문이 여러 `ServiceOrder`로 분해되자 `IncorrectResultSizeDataAccessException` 위험이 발생했고, 2번째 자원(`USIM` 등)이 소진될 경우 1번째 선점 자원이 `ASSIGNED` 상태로 방치되는 부분 누수가 발생할 수 있었습니다.
- [해결 과정]
  - `ServiceOrderRepository.findByProductOrderNoOrderByServiceOrderNoAsc` 리스트 조회와 `findByServiceOrderNoIn` 배치 조회로 전환해 N+1 및 다건 예외를 해소했습니다.
  - 다중 자원 할당 루프에서 실패 시 `claimedResourceIds` 목록을 순회해 즉시 `releaseResource()`를 호출하고 모든 하위 `ServiceOrder`를 `ROLLED_BACK` 처리하는 All-or-Nothing 보상을 적용했습니다.

</div>
</details>

<details>
<summary>2. OrderCatalogEventConsumer의 구체 어댑터 직접 의존으로 인한 Spring 컨텍스트 실패</summary>
<div markdown="1">

- [문제 상황 & 원인]
  - `OrderCatalogEventConsumer`가 생성자에서 `Resilience4jRemoteLookupAdapter` 구현 클래스를 직접 주입받도록 작성되어, 통합 테스트(`@MockBean RemoteLookupPort`) 구동 시 빈 타입 불일치로 `NoSuchBeanDefinitionException`이 발생했습니다.
- [해결 과정]
  - `RemoteLookupPort` 인터페이스에 `default void invalidateProductCache(String productCode) {}`를 정의해 의존성 역전 원칙(DIP)을 복원했습니다.
  - `OrderCatalogEventConsumer`가 `RemoteLookupPort`에 의존하도록 수정해 Mock 환경 호환성과 실운영 Caffeine 캐시 즉시 무효화를 동시에 충족했습니다.

</div>
</details>

<details>
<summary>3. strict 프로필에서 취약 기본 시크릿 및 데모 패스코드 노출 방지</summary>
<div markdown="1">

- [문제 상황 & 원인]
  - 개발 편의용 기본 시크릿이나 데모 패스코드가 `docker`/`prod`/`staging` 환경에서 환경변수 누락 시 그대로 활성화될 위험을 차단해야 했습니다.
- [해결 과정]
  - [NexusSecurityProperties.java](nexus-messaging-core/src/main/java/io/corenexus/core/security/NexusSecurityProperties.java)와 [AuthTokenController.java](nexus-gateway/src/main/java/io/corenexus/gateway/security/AuthTokenController.java)에서 `docker`/`prod`/`staging` 프로필 활성화 시 `NEXUS_JWT_SECRET`, `NEXUS_INTERNAL_HMAC_SECRET`(32바이트 이상), `NEXUS_DEMO_PASSCODE`(12자 이상, 기본값 거부)가 미설정이거나 약하면 기동 단계에서 `IllegalStateException`으로 Fail-Fast 차단합니다.

</div>
</details>

<details>
<summary>4. 다중 청구계정 이벤트 누락 및 당일 취소 회선의 결합 교차할인 집계 오차</summary>
<div markdown="1">

- [문제 상황 & 원인]
  - 고객이 2번째 이상 통합 청구계정을 지정해 주문해도 `OrderSnapshotPayload`·`ServiceActivatedPayload`에 `billingAccountId`가 없어 `Billing`이 항상 1번 기본 계정에 과금을 귀속했습니다. 또한 `applyBundleCrossDiscount()`가 `INITIAL` 건수만 집계해 당일 취소(`CANCEL_ADJUSTMENT`)된 회선까지 유효 회선으로 인정할 위험이 있었습니다.
- [해결 과정]
  - 두 이벤트 페이로드에 하위 호환 `Long billingAccountId` 필드를 추가(7-arg 생성자 유지)하고 `OrderFulfillmentService`에서 발행해 `BillingDomainService`가 지정 계정으로 정확히 합산하도록 수정했습니다.
  - `BillingChargeRepository.countActiveInitialLinesByPartyAndYm` JPQL에서 `CANCEL_ADJUSTMENT` 및 `CONVERSION_SETTLEMENT`가 존재하는 주문을 제외해 활성 회선만 집계하며, `recordUsageCharge`/`applyBundleCrossDiscount`에 교차 고객 소유권(BOLA) 검증을 추가했습니다.

</div>
</details>

---

## 실행 방법 · 테스트

### 1. IntelliJ IDEA 일괄 구동 (`local` 프로필: H2 + HTTP/HMAC 버스)

1. IntelliJ IDEA에서 `corenexus-msa` 폴더를 엽니다.
2. 최초 1회 프론트엔드 의존성을 설치합니다 (`cd nexus-frontend; npm install`).
3. 상단 Run Configuration에서 [AllInOneNexusMsa.xml](.idea/runConfigurations/AllInOneNexusMsa.xml) (`AllInOneNexusMsa`)를 실행하면 아래 6개 프로세스가 일괄 기동됩니다.
   - `1. NexusGateway (8080)` · `2. PartyCrmService (8081)` · `3. CatalogService (8082)` · `4. OrderFulfillmentService (8083)` · `5. BillingService (8084)` · `6. NexusFrontendDev (5173)`
4. 웹 콘솔 접속: `http://localhost:5173`
   - 데모 계정(`AuthTokenController`): `admin1` (`ROLE_ADMIN`), `agent1` (`ROLE_AGENT`), `engineer1` (`ROLE_ENGINEER`), `billing1` (`ROLE_BILLING_ADMIN`)
   - 로컬 기본 패스코드(`NEXUS_DEMO_PASSCODE` 미설정 시): `nexus-demo-2026!`

### 2. Docker Compose 전체 인프라 구동 (`docker` 프로필: Kafka + PostgreSQL x4 + Redis + Zipkin)

1. [.env.example](.env.example)을 `.env`로 복사하고 모든 값을 강력한 시크릿으로 입력합니다.
2. 백엔드 JAR 빌드 후 컨테이너 및 프론트엔드를 기동합니다.
   ```powershell
   .\gradlew.bat bootJar
   docker compose up --build -d
   cd nexus-frontend; npm run dev
   ```
   - React 통합 포털: `http://localhost:5173`
   - Kafka UI: `http://localhost:8090`
   - Zipkin 분산 추적: `http://localhost:9411`
   - `postgres-*`, `redis`, `kafka` 호스트 포트는 외부 노출 차단을 위해 `127.0.0.1` 루프백에만 바인딩되며, 각 인프라 `healthcheck`(`condition: service_healthy`) 통과 후 앱 컨테이너가 순서대로 기동됩니다.

### 3. 전체 빌드 및 테스트 검증 현황

- 백엔드 전체 테스트 및 `bootJar` (`.\gradlew.bat test bootJar --console=plain`): 19개 테스트 스위트 / 37개 테스트 전건 통과 (실패 0, 오류 0, 스킵 0)
- 프론트엔드 프로덕션 빌드 (`npm run build`): `tsc && vite build` 통과 (1638 modules transformed)
- 정적 감사 및 설정 검증: `@Autowired=0`, `System.out/err=0`, 로그 `+` 문자열 결합 `0`, 프론트엔드 `var=0`, `.env` 미추적, `docker compose config --quiet` 통과

### 4. 라이브 QA 스크립트 및 CI 실행

- GitHub Actions CI ([ci.yml](.github/workflows/ci.yml)): `main` push/PR 시 `./gradlew test bootJar`, `nexus-frontend` `npm ci && npm run build`, 정적 보안 감사를 자동 실행합니다.
- 라이브 E2E QA ([run-e2e-qa.ps1](qa/run-e2e-qa.ps1)): 인증/RBAC/로그아웃 폐기, `DRAFT -> PUBLISHED -> RETIRED` 캐시 무효화, 다중 계정 1:N `BUNDLE` -> 현장 완료 -> 2번 계정 명세, 취소 보상 및 교차할인 차단, Zero-PII AI 감사 검증
- 동시성·부하·Chaos QA ([run-load-resilience-qa.ps1](qa/run-load-resilience-qa.ps1)): 15병렬 동일 멱등키 1건 생성, 8병렬 무선 주문 무중복 자원 할당, `429` + `Retry-After` 검증, `-IncludeChaos` 지정 시 Catalog 일시중지 폴백 확인
  ```powershell
  # Docker Desktop 기동 및 컨테이너 빌드 후 실행 (NEXUS_DEMO_PASSCODE 설정 또는 -Passcode 인자 전달)
  docker compose up --build -d
  .\qa\run-e2e-qa.ps1
  .\qa\run-load-resilience-qa.ps1 -IncludeChaos
  ```
