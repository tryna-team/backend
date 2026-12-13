# TRYNA Backend

## 로컬 전체 서버 실행 (Docker)

Docker Desktop과 Docker Compose v2가 필요합니다. Java/Python은 컨테이너에 포함됩니다.
`backend`, `brain`, `graph-db` 레포를 같은 상위 폴더에 내려받으세요.

```text
tryna/
├── backend/
├── brain/
└── graph-db/
```

backend 폴더에서 `local.env.example`을 `.env.local`로 복사하고 개발용
`UPSTAGE_API_KEY`를 입력합니다. Windows PowerShell에서는
`Copy-Item local.env.example .env.local`, macOS에서는 아래 명령을 사용합니다.

```bash
cp local.env.example .env.local
bash run-local.sh
```

Windows PowerShell에서는 `./run-local.ps1`을 실행합니다. PowerShell 실행 절차는
추가했지만 실제 Windows PC 검증은 아직 하지 않았습니다. 레포 경로가 다르면
`.env.local`의 `BRAIN_PATH`, `GRAPH_DB_PATH`를 변경하세요. 최초 빌드는 OCR을 포함한 Python 의존성 때문에
시간과 디스크 공간이 필요합니다. Brain은 `linux/amd64`로 실행하므로 Apple Silicon에서는
Docker Desktop의 amd64 에뮬레이션 지원이 필요합니다.

| 서비스 | 로컬 주소 |
| --- | --- |
| Spring API | http://localhost:8080 |
| Spring 연결 상태 | http://localhost:8080/health |
| Brain API 문서 | http://localhost:8001/docs |
| Brain 연결 상태 | http://localhost:8001/api/v1/health |
| Neo4j Browser | http://localhost:7474 |
| PostgreSQL | localhost:15432 |
| Valkey | localhost:16379 |

포트 충돌 시 `.env.local`의 해당 포트를 변경합니다. 내부 서비스 주소는 변경하지 않아도 됩니다.
프론트 API 주소는 Spring 주소로 지정하고, 기존 토큰을 삭제한 뒤 로컬 비회원 시작을 진행합니다.
Spring과 Brain은 같은 내부 인증키 및 Valkey를 사용합니다. Brain의 기존 `.env`는
이 Compose 실행에서 읽지 않습니다. 필요한 값은 backend의 `.env.local`에 설정하세요.

실행 스크립트는 이미지를 빌드하고 DB를 시작한 뒤 그래프 초기화까지 수행합니다.
초기화 순서는 팀프로젝트 → 여행 → 놀기 → 학업 → 업무 → 경조사입니다.
최초 실행은 활성 지식 노드 121개에 대해 Upstage passage 임베딩을 생성하고
4096차원 cosine 벡터 인덱스 4개를 구성합니다. API 사용량이 발생합니다.
전송 대상은 지식베이스의 `embeddingText`입니다. 실제 추천 시에는 입력한 일정도 전송됩니다.
Health의 `UP`은 연결 상태이며 실제 추천 검증은 아래 별도 명령으로 수행합니다.
외부 AI는 인터넷과 유효한 개발용 Upstage 키가 필요합니다.

Seed는 파일 해시를 기록해 변경 없는 파일을 건너뜁니다. 적용된 seed 파일이 바뀌면
기존 데이터를 보호하기 위해 중단하므로 별도 migration이 필요합니다.
임베딩은 원문·모델·profile·차원이 동일하면 재생성하지 않으며 중단 후 재실행할 수 있습니다.
원본 Cypher 파일은 읽기 전용으로 마운트하며 수정하지 않습니다.
기존 벡터 인덱스의 설정이 다를 때는 자동 삭제하지 않고 오류로 안내합니다.
초기화를 동시에 여러 번 실행하지 마세요.

```bash
# 그래프 초기화만 실행 (최초 실행은 외부 API 호출)
docker compose --env-file .env.local -f compose.local.yaml run --rm graph-init
# 그래프 적재만 실행 (외부 API 호출 없음)
docker compose --env-file .env.local -f compose.local.yaml run --rm graph-init --seed-only
# 기본 API 검증 (외부 API 호출 없음)
docker compose --env-file .env.local -f compose.local.yaml run --rm verify-local
# 실제 추천 생성 → 일정·할 일 저장/재조회 (외부 API 사용량 발생)
docker compose --env-file .env.local -f compose.local.yaml run --rm verify-local --ai
```

검증 도구는 전용 비회원과 `[로컬 검증] 팀플 회의` 일정을 로컬 DB에 저장합니다.
추천 문구와 개수는 모델 응답에 따라 달라질 수 있습니다.
서버 재시작 후 검증 결과에 출력된 ID로 데이터 유지를 확인할 수 있습니다.

```bash
docker compose --env-file .env.local -f compose.local.yaml run --rm verify-local --check-event EVENT_ID
```

OCR 일정 추출을 사용할 때는 `GEMINI_API_KEY`도 설정해야 합니다.
구글 로그인·푸시 알림에 필요한 운영 인증 정보는 포함하지 않습니다.

```bash
# 상태 및 로그
docker compose --env-file .env.local -f compose.local.yaml ps
docker compose --env-file .env.local -f compose.local.yaml logs --tail=100 backend brain
# 종료 (PostgreSQL/Neo4j 데이터 보관)
docker compose --env-file .env.local -f compose.local.yaml stop
# 재실행
docker compose --env-file .env.local -f compose.local.yaml up -d --wait --wait-timeout 300
```

`.env.local`은 Git에 포함하지 않습니다. Neo4j 비밀번호는 최초 볼륨 생성 시 적용되므로
기존 데이터가 있는 상태에서 환경변수만 바꾸면 인증이 실패할 수 있습니다.
데이터가 필요한 경우 `down -v`를 사용하지 마세요.

> 짧은 일정 속 맥락을 이해하고, 실제로 필요한 할 일을 제안하는 관계 기반
> 일정 관리 서비스

## 📌 About TRYNA

**TRYNA**는 사용자가 입력한 짧은 일정 속 맥락을 이해하고, 일정 전후에
실제로 필요한 할 일을 제안하는 일정 관리 서비스입니다.

같은 "회의"라는 일정이라도 전공 팀플 회의와 동아리 네트워킹 회의는
사용자가 준비해야 하는 일이 다릅니다.

TRYNA는 이러한 차이를 단순 키워드 매칭으로 처리하지 않습니다.\
일정과 행동 사이의 맥락 관계를 구조화하고, 관계 기반으로 후보를 탐색한
뒤 사용자의 기존 정보와 DB 정보를 바탕으로 실제로 필요한 할 일만
선별합니다.

사용자는 추천된 할 일을 그대로 사용할 수도 있고, 필요 없는 항목을
삭제하거나 새로운 항목을 직접 추가할 수도 있습니다.

## 👥 Team
|                                    BE                                     |                                   BE                                    |                                  BE                                   |                                    BE                                    |                                  BE                                  |
|:-------------------------------------------------------------------------:|:-----------------------------------------------------------------------:|:---------------------------------------------------------------------:|:------------------------------------------------------------------------:|:--------------------------------------------------------------------:|
| <img src="https://github.com/taehyeon1998.png" width="150" height="150"/> | <img src="https://github.com/taerimiiii.png" width="150" height="150"/> | <img src="https://github.com/yeremeee.png" width="150" height="150"/> | <img src="https://github.com/hoondongseo.png" width="150" height="150"/> | <img src="https://github.com/Ubokchi.png" width="150" height="150"/> |
|    김태현<br/><a href="https://github.com/taehyeon1998">@taehyeon1998</a>    |     김태림<br/><a href="https://github.com/taerimiiii">@taerimiiii</a>     |      윤예림<br/><a href="https://github.com/yeremeee">@yeremeee</a>      |     서동훈<br/><a href="https://github.com/hoondongseo">@hoondongseo</a>     |      유다현<br/><a href="https://github.com/Ubokchi">@Ubokchi</a>       |

## 📚 Tech Stacks

| Type | Tool |
| :---: | :---: |
| Language | ![Java](https://img.shields.io/badge/Java-007396?style=for-the-badge&logo=openjdk&logoColor=white) |
| Framework | ![Spring Boot](https://img.shields.io/badge/Spring_Boot-6DB33F?style=for-the-badge&logo=springboot&logoColor=white) |
| ORM | ![Spring Data JPA](https://img.shields.io/badge/Spring_Data_JPA-6DB33F?style=for-the-badge&logo=spring&logoColor=white) |
| Security | ![Spring Security](https://img.shields.io/badge/Spring_Security-6DB33F?style=for-the-badge&logo=springsecurity&logoColor=white) |
| Database | ![PostgreSQL](https://img.shields.io/badge/PostgreSQL-4169E1?style=for-the-badge&logo=postgresql&logoColor=white) |
| API Documentation | ![Swagger](https://img.shields.io/badge/Swagger-85EA2D?style=for-the-badge&logo=swagger&logoColor=black) |
| In-Memory Store | ![Valkey](https://img.shields.io/badge/Valkey-FF4438?style=for-the-badge&logo=valkey&logoColor=white) |
| Build Tool | ![Gradle](https://img.shields.io/badge/Gradle-02303A?style=for-the-badge&logo=gradle&logoColor=white) |
| Version Control | ![Git](https://img.shields.io/badge/Git-F05032?style=for-the-badge&logo=git&logoColor=white) ![GitHub](https://img.shields.io/badge/GitHub-181717?style=for-the-badge&logo=github&logoColor=white) |
| Collaboration | ![Notion](https://img.shields.io/badge/Notion-000000?style=for-the-badge&logo=notion&logoColor=white) |

## 👥 Roles

| 담당 영역 | 담당자 | 담당 기능                              |
| --- | --- |------------------------------------|
| 인증/사용자 | 사이먼/서동훈 | 회원·비회원 인증, 사용자 계정 관리, 외부캘린더 연동     |
| 일정/캘린더 | 곤/김태현 | 일정 CRUD, 캘린더 조회, 자연어 일정 입력         |
| 분석/추천 | 레미/윤예림 | 일정 맥락 분석, 관계 기반 추천, LLM 후보 정제      |
| 준비/실행 항목 | 유복치/유다현 | 추천 항목 관리, 태스크 완료 처리, 라벨, 일정·캘린더 연동 |
| 알림/외부연동/공통 | 라포/김태림 | 일정 및 준비/실행항목 알림, 인프라               |

------------------------------------------------------------------------

## ✨ How It Works

``` text
사용자 일정 입력
       │
       ▼
Rule Based Parser + Kiwi
       │
       │ 일정 정보 구조화
       ▼
Neo4j
       │
       │ 관계 기반 할 일 후보 탐색
       ▼
Upstage LLM
       │
       │ 중복 통합 및 불필요한 후보 제거
       ▼
사용자 맞춤 할 일 제안
```

### 1. 일정 입력

사용자가 짧은 일정 제목을 입력합니다.

``` text
트라이나 전체 미팅
```

### 2. 일정 맥락 구조화

Rule Based Parser와 Kiwi를 사용하여 짧은 일정 속 정보를 구조화합니다.

``` text
트라이나 → 프로젝트 또는 그룹 맥락
미팅     → 일정 유형
전체     → 미팅의 범위
```

구조화된 데이터는 다음 단계의 추천 과정에서 활용됩니다.

``` json
{
  "title": "트라이나 전체 미팅",
  "eventType": "meeting",
  "contextTags": [
    "group_meeting",
    "people_meeting"
  ],
  "project": "tryna",
  "date": null,
  "time": null,
  "location": null
}
```

### 3. 관계 기반 후보 탐색

구조화된 일정 정보는 Neo4j 그래프 데이터베이스로 전달됩니다.

TRYNA는 일정과 행동 사이의 관계를 그래프로 관리하고, 현재 일정과 연결된
할 일 후보를 탐색합니다.

예를 들어 미팅 일정에서는 다음과 같은 후보가 탐색될 수 있습니다.

``` text
안건 정리
공유 자료 준비
회의록 준비
장소 확인
이동 시간 확인
교통편 확인
식당 후보 찾기
카페 후보 찾기
참석자 확인
```

### 4. 후보 정제

그래프에서 탐색한 모든 후보를 사용자에게 그대로 보여주지는 않습니다.

Upstage LLM이 다음 정보를 바탕으로 후보를 정제합니다.

-   사용자가 입력한 일정 정보
-   사용자가 기존에 입력한 정보
-   DB에 저장된 정보
-   Neo4j에서 탐색된 할 일 후보

이 과정에서 의미가 겹치는 항목을 묶고, 현재 일정에 불필요한 항목을
제거합니다.

### 5. 할 일 제안

최종적으로 사용자가 실제로 활용할 가능성이 높은 몇 개의 할 일만
제안합니다.

``` text
☑ 미팅 안건 정리하기
☐ 장소 및 이동시간 확인
☐ 주변 식당 후보 선정
```

추천 결과는 자동으로 강제 저장되지 않습니다.

사용자는 추천된 할 일을 자유롭게 수정할 수 있습니다.

-   추천 항목 사용
-   필요 없는 항목 삭제
-   새로운 할 일 직접 추가

TRYNA는 추천을 정답으로 제시하는 것이 아니라, 사용자가 부담 없이
받아들이고 수정할 수 있는 **가벼운 제안**으로 제공합니다.

------------------------------------------------------------------------

## 🔄 Recommendation Pipeline

| Step | Technology | Responsibility |
| --- | --- | --- |
| 1 | Rule Based Parser | 일정에서 규칙 기반 정보 추출 |
| 2 | Kiwi | 한국어 형태소 분석 및 일정 맥락 구조화 |
| 3 | Neo4j | 일정과 행동의 관계를 기반으로 후보 탐색 |
| 4 | Upstage LLM | 중복 후보 통합 및 불필요한 후보 제거 |
| 5 | TRYNA | 최종 할 일을 수정 가능한 형태로 제공 |

------------------------------------------------------------------------

## ✨ Main Features

### 📅 일정 관리

-   캘린더 메인 조회
-   일정 상세 조회
-   일정 생성
-   일정 수정
-   일정 삭제
-   사용자별 일정 관리

### 💬 자연어 일정 입력

-   짧은 자연어 일정 입력
-   일정 유형 및 맥락 분석
-   프로젝트 및 그룹 정보 추출
-   날짜, 시간, 장소 정보 구조화

### 🕸 관계 기반 할 일 추천

-   일정과 행동 사이의 관계 모델링
-   Neo4j 기반 관련 할 일 후보 탐색
-   일정 맥락에 따른 후보 확장
-   단순 키워드 매칭을 넘어선 관계 기반 추천

### 🤖 LLM 기반 후보 정제

-   사용자의 기존 정보 반영
-   DB 정보 기반 후보 정제
-   의미가 겹치는 추천 통합
-   불필요한 추천 제거
-   실제 활용 가능성이 높은 할 일 선별

### ✅ 사용자 피드백

-   추천된 할 일 사용
-   불필요한 추천 삭제
-   할 일 직접 추가
-   추천 결과 수정
-   사용자 변경 정보 기록

### 👤 회원 및 비회원 지원

-   회원 사용자 인증 및 식별
-   비회원 사용자 식별
-   인증 정보를 기반으로 한 일정 조회 및 저장
-   회원·비회원 공통 일정 API 사용

------------------------------------------------------------------------

## 🏗 Backend Architecture
![img.png](img.png)

``` text
Client
   │
   ▼
Controller
   │
   ▼
Service
   │
   ├── 일정 관리
   ├── 사용자 관리
   ├── 추천 결과 관리
   └── 피드백 관리
   │
   ├───────────────┐
   ▼               ▼
Relational DB     Recommendation Pipeline
                   │
                   ▼
            Rule Based Parser
                 + Kiwi
                   │
                   ▼
                 Neo4j
                   │
                   ▼
              Upstage LLM
                   │
                   ▼
               할 일 제안
```

------------------------------------------------------------------------

## 📂 Package Structure

프로젝트의 기본 패키지 구조는 `global`과 `domain`으로 구분합니다.

``` text
src/
└── main/
    ├── java/
    │   └── ...
    │       ├── global/
    │       │   ├── config/
    │       │   ├── exception/
    │       │   ├── response/
    │       │   ├── security/
    │       │   └── util/
    │       │
    │       └── domain/
    │           └── {domain}/
    │               ├── controller/
    │               │   └── docs/
    │               ├── service/
    │               ├── repository/
    │               ├── entity/
    │               ├── enums/
    │               └── dto/
    │
    └── resources/
        ├── application.yaml
        ├── application-local.yaml
        ├── application-prod.yaml
        └── application-test.yaml
```

각 계층은 다음 역할을 담당합니다.

  Layer            Responsibility
  ---------------- --------------------------------
  Controller       요청 및 응답 처리
  ControllerDocs   Swagger API 문서 작성
  Service          비즈니스 로직 및 트랜잭션 처리
  Repository       데이터 접근
  Entity           도메인 데이터 표현
  DTO              API 요청 및 응답 데이터 전달

------------------------------------------------------------------------

## 🔐 Authentication

TRYNA는 인증 정보를 기반으로 사용자를 식별합니다.

``` http
Authorization: Bearer {token}
```

회원과 비회원 모두 인증 정보를 통해 사용자를 식별하며, 일정 API에서는
인증된 사용자 정보를 기준으로 데이터를 조회하고 저장합니다.

------------------------------------------------------------------------

## 🔗 API Convention

API 경로는 다음 형식을 사용합니다.

``` text
/api/v1/{resources}
```

리소스명은 복수형 명사를 사용하며, 동작은 URL이 아닌 HTTP Method로
표현합니다.

  Method   Purpose
  -------- -----------
  GET      조회
  POST     생성
  PATCH    일부 수정
  DELETE   삭제

------------------------------------------------------------------------

## 📦 Common Response

### Success

``` json
{
  "success": true,
  "code": "COMMON_200",
  "message": "요청에 성공했습니다.",
  "data": {}
}
```

### Error

``` json
{
  "success": false,
  "code": "COMMON_400",
  "message": "잘못된 요청입니다.",
  "data": null
}
```

응답 데이터가 없는 경우 `data`는 `null`로 반환합니다.

------------------------------------------------------------------------

## 📖 API Documentation

API 문서는 Swagger와 OpenAPI를 기반으로 관리합니다.

실제 요청을 처리하는 Controller와 API 문서를 담당하는 ControllerDocs를
분리합니다.

``` text
domain/
└── {domain}/
    └── controller/
        ├── XxxController
        └── docs/
            └── XxxControllerDocs
```

API가 변경되면 Controller와 ControllerDocs를 함께 수정합니다.

------------------------------------------------------------------------

## ⚙️ Environment Configuration

환경별 설정 파일은 다음과 같이 관리합니다.

``` text
application.yaml        # 공통 설정
application-local.yaml  # 로컬 환경
application-prod.yaml   # 운영 환경
application-test.yaml   # 테스트 환경
```

민감 정보는 환경 변수 또는 별도의 로컬 설정 파일을 통해 관리하며 Git에
커밋하지 않습니다.

> ⚠️ `.env`, 인증 정보, API Key, 데이터베이스 비밀번호 등의 민감 정보는
> 저장소에 커밋하지 않습니다.

------------------------------------------------------------------------

## 🌿 Git Convention

### Branch Naming

``` text
type/nickname/issueNumber-task
```

``` text
feat/nickname/1-create-event
bug/nickname/2-calendar-response
docs/nickname/3-api-docs
```

### Commit Message

``` text
type: subject
```

``` text
feat: 일정 생성 API 추가
bug: 캘린더 조회 오류 수정
docs: README 작성
refactor: 일정 서비스 구조 개선
```

### Merge Flow

``` text
feat/*      ─┐
bug/*        │
docs/*       │
style/*      ├──> develop ──> main
refactor/*   │
chore/*     ─┘

hotfix/* ──> main
         └─> develop
```

`main` 브랜치에는 직접 작업하지 않으며, PR은 AI 코드 리뷰 확인
후 병합합니다.

------------------------------------------------------------------------
