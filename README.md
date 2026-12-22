# Crypto Tx Guard API

ESOF401 – Software Deployment and Maintenance final projesi kapsamında geliştirilen, işlem öncesi risk skorlama servisi.

Crypto Tx Guard API, bir cüzdan veya dApp işlemi ağa göndermeden önce devreye giren bir **işlem güvenlik duvarıdır**. İşlem verisini 4 katmanlı kural motorundan geçirir. Karşılığında `ALLOW`, `REVIEW` veya `BLOCK` kararı, 0–100 arası bir güven skoru ve okunabilir gerekçeler döner.

Servis harici bir RPC düğümüne, ücretli API anahtarına veya veritabanına bağlı olmadan **kendi içinde (offline-first, in-memory)** çalışır. Bu sayede her bilgisayarda aynı şekilde ayağa kalkar.

Mimari ve planlama raporu: [docs/ESOF401_Mimari_Raporu_Crypto_Tx_Guard_API.md](docs/ESOF401_Mimari_Raporu_Crypto_Tx_Guard_API.md)

## Mimari

![Crypto Tx Guard API mimari diyagramı](docs/architecture-diagram.png)

Diyagram; GitHub Actions ve GHCR akışını, Docker Compose içindeki beş servisi (app, prometheus, grafana, loki, alloy) ve kod, metrik, log yolunu gösterir. Vektör kaynak: [`docs/architecture-diagram.svg`](docs/architecture-diagram.svg); Word raporu için PNG kopyası: [`docs/architecture-diagram.png`](docs/architecture-diagram.png).

## Kullanılan teknolojiler

- Java 21, Spring Boot 3.5.4 (Web, Validation, Actuator)
- Micrometer ve Prometheus ucu (`/actuator/prometheus`)
- Prometheus, Grafana, Loki ve Grafana Alloy (izleme ve log toplama; provisioning ile hazır dashboard, alarm ve veri kaynakları)
- Maven, JUnit 5, MockMvc
- ECS biçiminde yapısal JSON loglama
- Docker (multi-stage imaj) ve Docker Compose
- GitHub Actions (CI/CD) ve GHCR

## API uçları

| Method | Yol | Açıklama |
|---|---|---|
| `POST` | `/api/tx/evaluate` | İşlemi değerlendirir; karar, güven skoru ve gerekçeleri döner. |
| `GET` | `/api/watchlist` | Bellekteki kara listeyi (`address`, `label`) listeler. |
| `POST` | `/api/watchlist` | Çalışma anında kara listeye adres ekler. |
| `GET` | `/health` | Durum, aktif kural sayısı ve öğrenci kimliğini döner. |

Actuator uçlarından yalnızca `health` ve `prometheus` açıktır: `/actuator/health`, `/actuator/prometheus`.

### Örnek istek

`POST /api/tx/evaluate`:

```json
{
  "fromAddress": "0x71C7656EC7ab88b098defB751B7401B5f6d8976F",
  "toAddress": "0xdead00000000000000000000000000000000beef",
  "chain": "ethereum",
  "token": "USDC",
  "amountUsd": 25000,
  "calldata": "0x095ea7b3000000000000000000000000deadbeef00000000000000000000000000000000ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff"
}
```

### Örnek yanıt

```json
{
  "evaluationId": "txg-a7bf76e3",
  "decision": "BLOCK",
  "trustScore": 0,
  "detectedIntent": "UNLIMITED_ERC20_APPROVE",
  "addressLabel": "Known Wallet Drainer (Local Threat Intel)",
  "triggeredRules": [
    "BLACKLISTED_DESTINATION",
    "UNLIMITED_ERC20_APPROVAL",
    "HIGH_VALUE"
  ],
  "recommendation": "Islem engellendi: Hedef adres bilinen oltalama/drainer kara listesinde yer aliyor.",
  "evaluatedAt": "2026-12-22T10:24:24Z"
}
```

`GET /health` yanıtı:

```json
{
  "status": "UP",
  "service": "crypto-tx-guard",
  "activeRuleCount": 6,
  "studentId": "20222022429",
  "timestamp": "2026-12-22T10:24:24Z"
}
```

## Kural motoru ve puanlama

Puan 100'den başlar. Tetiklenen her bulgu ağırlığını puandan düşer. Sonuç 0–100 aralığına sınırlanır. Kara liste eşleşmesi bir **veto**dur; diğer bulgulara bakılmaksızın puanı 0 yapar.

| Kural sınıfı | Sinyal kodu | Puan etkisi |
|---|---|---|
| `BlacklistRule` | `BLACKLISTED_DESTINATION` | Veto → 0 |
| `CalldataIntentRule` | `NFT_FULL_APPROVAL` | −50 |
| `CalldataIntentRule` | `UNLIMITED_ERC20_APPROVAL` | −40 |
| `HighValueRule` | `HIGH_VALUE_CRITICAL` | −35 (50.000 USD üzeri) |
| `HighValueRule` | `HIGH_VALUE` | −20 (10.000 USD üzeri, 50.000 USD'yi aşmayan) |
| `VelocityRule` | `VELOCITY_ANOMALY` | −35 (son 60 saniyede 5 ve üzeri deneme) |
| `SelfOrZeroTransferRule` | `SELF_OR_ZERO_TRANSFER` | −25 |
| `VerifiedProtocolRule` | `VERIFIED_PROTOCOL` | +15 (tavan 100) |

Karar bantları:

- **70–100 → `ALLOW`** (INFO logu)
- **40–69 → `REVIEW`** (WARN logu)
- **0–39 → `BLOCK`** (ERROR logu)

Notlar:

- `HIGH_VALUE_CRITICAL` ve `HIGH_VALUE` birlikte tetiklenmez.
- `UNLIMITED_ERC20_APPROVAL` için `approve` çağrısındaki tutar `MAX_UINT256` olmalıdır.
- `NFT_FULL_APPROVAL` yalnızca `setApprovalForAll` çağrısında `approved = true` ise üretilir; yetki kaldırma cezalandırılmaz.
- Hız penceresi 60 saniyedir. Değerlendirilen istek de pencereye dahildir; 5. deneme ve sonrası `VELOCITY_ANOMALY` üretir. Eski zaman damgaları her istekte temizlenir.
- `VERIFIED_PROTOCOL` bonusu yalnızca başka bir bulgu puanı düşürdüğünde etkili olur (ör. `HIGH_VALUE` + `VERIFIED_PROTOCOL` = 95). Hedef kara listedeyse bonus üretilmez.
- `triggeredRules` yalnızca yukarıdaki sinyal kodlarını içerir. Sıra, kural sınıfı adının alfabetik sırasıdır.
- `detectedIntent` değerleri: `NATIVE_TRANSFER`, `ERC20_TRANSFER`, `ERC20_APPROVE`, `UNLIMITED_ERC20_APPROVE`, `NFT_SET_APPROVAL_FOR_ALL`, `UNKNOWN_CONTRACT_CALL`, `UNKNOWN`.
- `addressLabel`, hedef adres kara listedeyse kara liste etiketi; değilse doğrulanmış protokol etiketidir. İkisi de değilse alan yanıtta yer almaz.

## Giriş doğrulaması

- **Adresler:** Baştaki ve sondaki boşluklar atılır, `Locale.ROOT` ile küçük harfe çevrilir, ardından `^0x[a-f0-9]{40}$` kalıbına uygunluk kontrol edilir. EIP-55 karışık harf yazımı kabul edilir. Tüm karşılaştırmalar küçük harfli biçimle yapılır.
- **`chain`:** `ethereum`, `arbitrum`, `base`, `polygon` değerlerinden biri olmalıdır. Boşluklar atılır ve küçük harfe çevrilir.
- **`amountUsd`:** Zorunludur ve 0 veya daha büyük olmalıdır.
- **`token`, `calldata`:** İsteğe bağlıdır. Bozuk veya eksik `calldata` sinyal üretmez; `detectedIntent` değeri `UNKNOWN` olur.
- **Geçersiz istek:** `400 Bad Request` ile reddedilir ve WARN logu yazılır. Hata gövdesi: `timestamp`, `status`, `error`, `message`, `path`.
- **Watchlist (`POST /api/watchlist`):** `address` zorunludur ve aynı adres kurallarıyla doğrulanır. `label` isteğe bağlıdır; verilmezse `Manual Watchlist Entry (Runtime)` kullanılır. Aynı adres ikinci kez eklenmez; mevcut kayıt ve etiket korunur, istek `200` ile başarılı sayılır.

## Çalıştırma

Gereksinimler: Java 21 (Temurin 21 ile denendi) ve Maven 3.x (3.10.1 ile denendi).

```bash
git clone https://github.com/<kullanici>/crypto-tx-guard.git
cd crypto-tx-guard

# Geliştirme modu
mvn spring-boot:run

# veya paketleyip çalıştırma
mvn -DskipTests package
java -jar target/crypto-tx-guard-1.0.0.jar
```

Uygulama `http://localhost:8080` adresini dinler. Hızlı kontrol:

```bash
curl http://localhost:8080/health
```

### Docker ile çalıştırma

İmaj iki aşamada derlenir. İlk aşama `maven:3.9-eclipse-temurin-21-alpine` imajıyla JAR dosyasını üretir. İkinci aşama `eclipse-temurin:21-jre-alpine` imajı üzerinde `app` adlı kök olmayan kullanıcıyla çalışır. `app` servisi 8080 portunu dinler ve `/health` ucuyla sağlık kontrolü yapar.

```bash
# İmajı derle ve tüm servisleri (app, prometheus, grafana, loki, alloy) başlat
docker compose up -d --build

# Durum ve sağlık kontrolü
docker compose ps
curl http://localhost:8080/health

# Loglar
docker compose logs -f app

# Durdur
docker compose down
```

Compose olmadan yalnız imaj:

```bash
docker build -t crypto-tx-guard:local .
docker run --rm -p 8080:8080 -e STUDENT_ID=20222022429 crypto-tx-guard:local
```

### Örnek istekler

```bash
# Kara listeli hedef + sınırsız approve + 25.000 USD -> BLOCK, 0
curl -s -X POST http://localhost:8080/api/tx/evaluate \
  -H "Content-Type: application/json" \
  -d '{"fromAddress":"0x71C7656EC7ab88b098defB751B7401B5f6d8976F","toAddress":"0xdead00000000000000000000000000000000beef","chain":"ethereum","token":"USDC","amountUsd":25000,"calldata":"0x095ea7b3000000000000000000000000deadbeef00000000000000000000000000000000ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff"}'

# Temiz işlem -> ALLOW, 100
curl -s -X POST http://localhost:8080/api/tx/evaluate \
  -H "Content-Type: application/json" \
  -d '{"fromAddress":"0x2222222222222222222222222222222222222222","toAddress":"0x3333333333333333333333333333333333333333","chain":"ethereum","token":"USDC","amountUsd":100}'

# Watchlist listeleme ve ekleme
curl -s http://localhost:8080/api/watchlist
curl -s -X POST http://localhost:8080/api/watchlist \
  -H "Content-Type: application/json" \
  -d '{"address":"0x1111111111111111111111111111111111111111","label":"Test Drainer"}'
```

## İzleme ve loglama (Prometheus, Grafana, Loki, Alloy)

`docker compose up -d` beş servisi aynı ağda başlatır:

| Servis | Adres | Açıklama |
|---|---|---|
| `app` | `http://localhost:8080` | Risk skorlama servisi |
| `prometheus` | `http://localhost:9090` | `app:8080/actuator/prometheus` ucunu 5 saniyede bir tarar |
| `grafana` | `http://localhost:3001` | Yerel yönetici hesabı: `admin` / `admin` |
| `loki` | `http://localhost:3100` | Log deposu; Grafana'da `Loki` veri kaynağı olarak tanımlıdır |

`alloy` servisi `app` konteynerinin loglarını okuyup Loki'ye gönderir. Arayüzü dışarıya açılmaz; durum ve hata logları `docker compose logs alloy` ile görülür.

Grafana'da `http://localhost:3001/d/crypto-tx-guard` adresindeki `Crypto Tx Guard API – Yaşar KAR – 20222022429` dashboard'u açılır. Dashboard, alarm kuralları ve veri kaynakları `monitoring/grafana/provisioning/` altından otomatik yüklenir; arayüzden düzenlenmez.

Dashboard panelleri:

1. **Transaction decisions per second:** `ALLOW`, `REVIEW` ve `BLOCK` kararlarının saniyedeki hızı (`txguard_evaluations_total`).
2. **HTTP 5xx error ratio:** 5xx yanıtlarının tüm HTTP yanıtlarına oranı; 5xx yoksa 0 görünür.
3. **HTTP request rate by status:** HTTP isteklerinin durum koduna göre hızı.
4. **Request latency p95:** HTTP istek süresinin 95. yüzdelik değeri (`http_server_requests_seconds_bucket`).
5. **Watchlist size:** Bellekteki kara liste adres sayısı (`txguard_watchlist_size`).
6. **Log volume by level:** Loki'deki log satırlarının saniyedeki sayısı, ECS log seviyesine göre gruplanmış.
7. **Logs by level:** `app` konteynerinin ECS JSON logları; üstteki **Log level** listesiyle `All`, `INFO`, `WARN` veya `ERROR` seçilir.

Alarm kuralı (`HTTP 5xx error ratio above 5%`) Grafana'nın kendi alarm motoruyla 30 saniyede bir değerlendirilir. 5xx oranı 2 dakika boyunca %5'in üzerinde kalırsa kural `Firing` durumuna geçer. Trafik yoksa kural sessiz kalır (`OK`).

Log akışı:

1. `app` logları ECS JSON biçiminde standart çıktıya yazar.
2. Grafana Alloy, Docker soketi üzerinden yalnızca `txguard.logs: "true"` etiketli konteynerlerin loglarını okur.
3. Alloy, JSON satırındaki `log.level` ve `service.name` alanlarını Loki etiketi yapar (`level`, `service`). Ayrıca her log akışına sabit `student` etiketi ekler (`Yaşar KAR - 20222022429`).
4. Loki logları `loki-data` hacminde saklar. Grafana log paneli `{service="crypto-tx-guard", level=~"$level"}` sorgusunu kullanır. Prometheus `crypto-tx-guard` hedefi de aynı `student` etiketini taşır.

Kontrol komutları:

```bash
# Prometheus hedefleri: crypto-tx-guard -> up
curl -s http://localhost:9090/api/v1/targets

# Grafana'da hazır dashboard ve alarm kuralı
curl -s -u admin:admin "http://localhost:3001/api/search?type=dash-db"
curl -s -u admin:admin http://localhost:3001/api/v1/provisioning/alert-rules

# Loki'deki log seviyeleri ve ERROR logları
curl -s http://localhost:3100/loki/api/v1/label/level/values
curl -s -G http://localhost:3100/loki/api/v1/query_range \
  --data-urlencode 'query={service="crypto-tx-guard", level="ERROR"}' --data-urlencode 'limit=5'
```

Dashboard başlığındaki ad ve öğrenci numarası `crypto-tx-guard.json` içindeki `title` alanındadır. Gerçek ad soyad ve numarayı yazmak için bu alanı düzenleyip `docker compose restart grafana` çalıştırın.

## Trafik üretimi (`scripts/traffic.sh`)

`scripts/traffic.sh` üç karar bandından da trafik üretir. Her istek yeni bir gönderici adresi kullanır; böylece `VELOCITY_ANOMALY` tetiklenmez. Script yalnızca `bash` ve `curl` ister; Docker Compose yığını ve yerel uygulama (`mvn spring-boot:run` veya `java -jar`) için aynıdır.

| İstek | Girdi | Beklenen karar | Puan | Log seviyesi |
|---|---|---|---|---|
| `normal` | 100 USD temiz transfer | `ALLOW` | 100 | INFO |
| `suspicious` | Sınırsız ERC20 approve (`UNLIMITED_ERC20_APPROVAL`) | `REVIEW` | 60 | WARN |
| `blocked` | Kara listeli hedef + sınırsız approve + 25.000 USD | `BLOCK` | 0 | ERROR |

```bash
# Docker Compose yığını açıkken: Ctrl+C'ye kadar 2 saniyede bir tur atar
scripts/traffic.sh

# Yerelde (mvn spring-boot:run veya java -jar) 5 tur, 1 saniye aralıkla
ROUNDS=5 INTERVAL=1 scripts/traffic.sh

# Farklı adres veya port
BASE_URL=http://localhost:8080 ROUNDS=3 scripts/traffic.sh
```

| Değişken | Varsayılan | Açıklama |
|---|---|---|
| `BASE_URL` | `http://localhost:8080` | API adresi |
| `ROUNDS` | `0` | Tur sayısı; `0` ise Ctrl+C'ye kadar sürer |
| `INTERVAL` | `2` | Turlar arası bekleme (saniye) |

Her tur 3 istek gönderir ve gelen kararı beklenen kararla karşılaştırır. Beklenmeyen karar varsa script çıkış kodu 1 ile biter.

## Yapılandırma

`src/main/resources/application.yml` içindeki başlıca ayarlar:

| Anahtar | Varsayılan | Açıklama |
|---|---|---|
| `server.port` | `8080` | HTTP portu |
| `management.endpoints.web.exposure.include` | `health,prometheus` | Açılan Actuator uçları |
| `management.metrics.distribution.percentiles-histogram.http.server.requests` | `true` | HTTP gecikme histogramı; p95 paneli için gerekli |
| `logging.structured.format.console` | `ecs` | Konsol loglarının ECS JSON biçimi |
| `txguard.threat-intel.path` | `classpath:threat-intel.json` | Tehdit istihbaratı dosyası |
| `txguard.velocity.window-seconds` | `60` | Hız kuralı penceresi (saniye) |
| `txguard.velocity.max-attempts` | `5` | `VELOCITY_ANOMALY` için gereken deneme sayısı |
| `txguard.student-id` | `${STUDENT_ID:20222022429}` | `GET /health` yanıtındaki `studentId` |

Ortam değişkenleri için şablon `.env.example` dosyasındadır. Yerelde değerler komut satırından verilir:

```bash
STUDENT_ID=20222022429 mvn spring-boot:run
```

`docker compose` ise proje kökündeki `.env` dosyasını otomatik okur:

| Değişken | Varsayılan | Açıklama |
|---|---|---|
| `STUDENT_ID` | `20222022429` | `GET /health` yanıtındaki `studentId`; Compose `app` servisine aktarılır |
| `APP_PORT` | `8080` | Compose'da `app` servisinin host portu |
| `PROMETHEUS_PORT` | `9090` | Compose'da `prometheus` servisinin host portu |
| `GRAFANA_PORT` | `3001` | Compose'da `grafana` servisinin host portu (konteyner içi port 3000) |
| `GRAFANA_ADMIN_USER` | `admin` | Grafana yerel yönetici kullanıcısı |
| `GRAFANA_ADMIN_PASSWORD` | `admin` | Grafana yerel yönetici parolası; yalnızca yerel kullanım içindir |
| `LOKI_PORT` | `3100` | Compose'da `loki` servisinin host portu |

Gerçek `.env` dosyası `.gitignore` ile dışlanmıştır ve repoya commit edilmez.

## Testler

```bash
mvn test
```

Testler dış servis gerektirmez; `threat-intel.json` sınıf yolundan okunur. Kapsam:

- 6 kural sınıfı için birim testleri
- Adres normalizasyonu ve karar bantları
- `TxEvaluationService`: puanlama, veto, tek ve birleşik bulgular, doğrulama katmanı
- MockMvc ile 4 endpoint (`/health`, `POST /api/tx/evaluate`, `GET` ve `POST /api/watchlist`)

## CI/CD hattı

`.github/workflows/ci.yml` şu olaylarda çalışır: `main` dalına push, `main` dalına pull request ve elle tetikleme (`workflow_dispatch`).

Adımlar tek iş (job) içinde sırayla çalışır:

1. **Build:** JDK 21 (Temurin) kurulur, Maven bağımlılıkları önbelleğe alınır ve `mvn -B compile` çalışır.
2. **Test:** `mvn -B test` ile tüm birim ve MockMvc testleri çalışır.
3. **Package:** Docker imajı `ghcr.io/<owner>/<repo>:<commit-sha>` ve `:latest` etiketleriyle derlenir. JAR, Dockerfile'ın derleme aşamasında üretilir.
4. **GHCR push:** Yalnızca `main` dalında çalışır. `GITHUB_TOKEN` ile `ghcr.io` girişi yapılır (`packages: write` izni) ve iki etiket birlikte gönderilir. Pull request'lerde imaj yalnızca derlenir, push edilmez.

Repoda saklı sır yoktur. İmaj adı `ghcr.io/<owner>/<repo>` biçimindedir ve küçük harfe çevrilir.

## Tehdit istihbaratı

`src/main/resources/threat-intel.json` iki liste içerir: `blacklist` (kara liste) ve `verifiedProtocols` (doğrulanmış protokoller). Uygulama açılışta dosyayı yükler, adresleri küçük harfe çevirir ve doğrular. Geçersiz adres varsa uygulama başlamaz.

Dosyadaki kayıtlar yerel ve sentetiktir (ör. `Known Wallet Drainer (Local Threat Intel)`). Gerçek zamanlı bir tehdit akışı değildir.

## Proje yapısı

```text
.
├── .github/workflows/ci.yml           # Build → Test → Package (Docker imajı) → GHCR push
├── docs/
│   ├── ESOF401_Mimari_Raporu_Crypto_Tx_Guard_API.md  # Mimari ve planlama raporu
│   ├── architecture-diagram.svg       # Mimari diyagram (vektör kaynak)
│   ├── architecture-diagram.png       # Mimari diyagram (Word raporu için PNG)
│   └── evidence/                      # Kanıt ekran görüntüleri
├── monitoring/
│   ├── prometheus/prometheus.yml             # app:8080/actuator/prometheus scrape ayarı
│   ├── loki/loki-config.yml                  # Loki depolama ve şema ayarı
│   ├── alloy/config.alloy                    # app loglarını Loki'ye gönderen ajan
│   └── grafana/provisioning/
│       ├── datasources/prometheus.yml        # Prometheus veri kaynağı
│       ├── datasources/loki.yml              # Loki veri kaynağı
│       ├── dashboards/dashboards.yml         # Dashboard sağlayıcı
│       ├── dashboards/crypto-tx-guard.json   # 7 panelli dashboard
│       └── alerting/rules.yml                # 5xx hata oranı alarm kuralı
├── scripts/traffic.sh                 # Normal (ALLOW), şüpheli (REVIEW) ve engelli (BLOCK) trafik
├── src/main/java/com/esof401/txguard/
│   ├── TxGuardApplication.java
│   ├── controller/                    # 4 endpoint ve hata yönetimi
│   ├── model/                         # DTO'lar, Decision, RuleFinding, AddressNormalizer, CalldataParser
│   ├── rules/                         # RiskRule arayüzü ve 6 kural sınıfı
│   └── service/                       # TxEvaluationService, ThreatIntelStore, VelocityTracker
├── src/main/resources/
│   ├── application.yml
│   └── threat-intel.json
├── src/test/java/com/esof401/txguard/  # Birim ve MockMvc testleri
├── .env.example                       # Ortam değişkeni şablonu (gerçek sır içermez)
├── .gitignore
├── Dockerfile                         # Multi-stage: Maven + JDK 21 derleme, Temurin 21 JRE Alpine çalışma
├── .dockerignore
├── docker-compose.yml                 # app, prometheus, grafana, loki ve alloy servisleri
├── pom.xml
└── README.md
```

## Bilinen sınırlamalar

- **Watchlist kalıcı değildir:** Kayıtlar bellekte tutulur. Uygulama yeniden başlatıldığında çalışma anında eklenen adresler silinir; yalnızca `threat-intel.json` içeriği kalır.
- **Watchlist kimlik doğrulaması yoktur:** `POST /api/watchlist` ucu demo kolaylığı için açıktır. Servis yalnızca `localhost` veya Docker iç ağından kullanılmalıdır. İnternete açık bir ortamda kimlik doğrulama eklenmelidir.
- **Silme ve güncelleme ucu yoktur:** Yalnızca listeleme ve ekleme uçları vardır.
- **Zincir üstü veri okunmaz:** Adres, bakiye veya sözleşme doğrulaması harici bir RPC ile yapılmaz. Tüm analiz yerel dosya ve kurallarla çalışır.
- **Tehdit listesi yereldir:** Kara liste ve doğrulanmış protokol listesi gerçek zamanlı bir kaynaktan gelmez.
- **Log saklama:** Loki tek düğüm olarak çalışır ve logları `loki-data` Docker hacminde saklar. `docker compose down -v` hacimleri ve logları siler.

## Güvenlik

- Repoda parola, API anahtarı veya erişim token'ı yoktur. `.env` dosyaları `.gitignore` ile dışlanmıştır. `.env.example` yalnızca örnek değer içerir.
- CI hattı GHCR'ye giriş ve push için deponun kendi `GITHUB_TOKEN` değerini kullanır. Repoda saklı parola veya token yoktur.
- Grafana'nın yerel yönetici hesabı varsayılan olarak `admin` / `admin` değerlerini kullanır. Bu hesap yalnızca yerel gösterim içindir. Başka bir değer için `.env` dosyasında `GRAFANA_ADMIN_PASSWORD` tanımlayın.
- Bir güvenlik açığı veya yanlış yapılandırma bulursanız lütfen bir issue açın.

## Kanıt ekran görüntüleri

`docs/evidence/` klasöründe teslim için toplanan ekran görüntüleri vardır:

| Dosya | İçerik |
|---|---|
| `01-grafana-dashboard.png` | Grafana dashboard'u; başlıkta ad ve öğrenci numarası, 7 panel canlı veriyle |
| `02-prometheus-targets.png` | Prometheus Targets; `crypto-tx-guard` hedefi `UP` |
| `03-loki-log-search.png` | Grafana Explore'da Loki log araması (`ERROR` ve `WARN` logları) |
| `04-github-actions.png` | GitHub Actions CI koşusu (Build → Test → Package → GHCR push) |

## Yol haritası

- **2. Hafta (tamamlandı):** Multi-stage `Dockerfile`, `.dockerignore`, `docker-compose.yml` (`app` servisi) ve GitHub Actions `ci.yml` (Build → Test → Package → GHCR push).
- **3. Hafta (tamamlandı):** Prometheus + Grafana (scrape, 7 panelli dashboard, 5xx hata oranı alarm kuralı), Grafana Alloy + Loki loglama (bonus; dashboard'da level bazlı log paneli) ve `scripts/traffic.sh` (normal, şüpheli ve engelli trafik).
- **4. Hafta (devam ediyor):** Mimari diyagram `docs/architecture-diagram.svg` olarak eklendi; PNG kopyası `docs/architecture-diagram.png`. Kanıt ekran görüntüleri `docs/evidence/` klasöründe toplandı. Sırada final Word raporu (konfigürasyon açıklamaları, kanıtlar, sorunlar ve dersler) ve temiz klon ile tekrarlanabilirlik testi var.
