# CoreNexus 차세대 BSS/OSS MSA & 메시징 플랫폼

11개 도메인과 Java/React 요건을 Bounded-Context MSA + Transactional Outbox + Dual-Mode 메시징(로컬 HTTP / Apache Kafka KRaft) + CQRS + Resilience4j CircuitBreaker + 보상 Saga 구조로 고도화한 프로젝트입니다. 

## 1. 서비스 토폴로지

| 모듈 | 포트 | 소유 도메인 및 핵심 역할 |
| :--- | :---: | :--- |
| `nexus-messaging-core` | - | EventEnvelope, Transactional Outbox/Relay, Idempotent Consumer, DLQ, PII 마스킹 |
| `nexus-gateway` | `8080` | Spring Cloud Gateway, Resilience4j Fallback, CORS, 통합 헬스 프로브 (`/api/v1/msa/topology`) |
| `nexus-service-party-crm` | `8081` | Party & Shared Biz. Service, CRM, `crm_order_ref` CQRS Read Model |
| `nexus-service-catalog` | `8082` | EPC, Marketing & Offering, Partner 정책 및 Outbox 변경 이벤트 발행 |
| `nexus-service-order-fulfillment` | `8083` | Product Order(무/유선), Service Order, Resource Order, Fulfilment_유선, 당일 취소 보상 Saga |
| `nexus-service-billing` | `8084` | Billing 일할·할인·수수료, CQRS 스냅샷 테이블 기반 MyBatis 정산, Kafka/DLQ Consumer |
| `nexus-frontend` | `5173` | React 18 + TypeScript + Vite 통합 포털 (Outbox·DLQ·CQRS 모니터링 화면 포함) |

## 2. IntelliJ IDEA 실행 방법

1. IntelliJ IDEA에서 `corenexus-msa` 폴더를 엽니다.
2. 상단 Run Configuration에서 `AllInOneNexusMsa`를 실행하면 `Gateway(8080)` + 4개 마이크로서비스(`8081~8084`) + `Frontend(5173)`가 함께 기동됩니다. (최초 실행 전 `nexus-frontend`에서 `npm install` 1회 필요)
3. Docker Compose(Kafka KRaft + Kafka UI + Zipkin + 4개 PostgreSQL DB) 환경 실행:
   ```powershell
   .\gradlew.bat bootJar
   docker compose up --build -d
   ```
   - React 포털: http://localhost:5173
   - Kafka UI (Docker 모드): http://localhost:8090
   - Zipkin 분산 추적 (Docker 모드): http://localhost:9411

## 3. 보안 및 환경 변수 (GitHub 공개 시 필독)

- 실제 시크릿은 저장소에 커밋하지 않습니다. `.env.example`을 `.env`로 복사한 뒤 값을 채워 사용하며, `.env`는 `.gitignore`로 제외됩니다.
- `docker`/`prod`/`staging` 프로필은 아래 값이 없거나 약하면 기동을 거부합니다(Fail-Fast).
  - `NEXUS_JWT_SECRET`, `NEXUS_INTERNAL_HMAC_SECRET`: 32바이트 이상 무작위 값
  - `NEXUS_DB_PASSWORD`, `NEXUS_DEMO_PASSCODE`(12자 이상)
- `local` 프로필에서만 개발 전용 기본 키/패스코드가 적용되며 경고 로그가 출력됩니다. 외부에 노출되는 환경에서는 절대 사용하지 마세요.
- 로컬 H2 데이터(`data/`), 로그, IDE 설정(`.idea/` 중 실행 구성 제외), 빌드 산출물, 키/인증서 파일은 `.gitignore` 대상입니다.
- JDK 경로 등 개인 환경 설정은 저장소가 아닌 사용자 홈의 `~/.gradle/gradle.properties`에 둡니다 (`org.gradle.java.home=...`).
- 샘플 데이터의 고객명·연락처·식별번호는 모두 가상의 값입니다.
