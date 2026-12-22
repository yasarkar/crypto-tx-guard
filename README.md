# Crypto Tx Guard API

ESOF401 – Software Deployment and Maintenance final projesi kapsamında geliştirilen, işlem öncesi risk skorlama servisi.

Crypto Tx Guard API, bir cüzdan veya dApp işlemi ağa göndermeden önce devreye giren bir **işlem güvenlik duvarıdır**. İşlem verisini 4 katmanlı kural motorundan geçirir. Karşılığında `ALLOW`, `REVIEW` veya `BLOCK` kararı, 0–100 arası bir güven skoru ve okunabilir gerekçeler döner.

Servis harici bir RPC düğümüne, ücretli API anahtarına veya veritabanına bağlı olmadan **kendi içinde (offline-first, in-memory)** çalışır. Bu sayede her bilgisayarda aynı şekilde ayağa kalkar.

Mimari ve planlama raporu: [docs/ESOF401_Mimari_Raporu_Crypto_Tx_Guard_API.md](docs/ESOF401_Mimari_Raporu_Crypto_Tx_Guard_API.md)

## Kullanılan teknolojiler

- Java 21, Spring Boot 3.5.4 (Web, Validation, Actuator)
- Micrometer ve Prometheus ucu (`/actuator/prometheus`)
- Maven, JUnit 5, MockMvc
- ECS biçiminde yapısal JSON loglama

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
  "studentId": "ESOF401",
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

## Yapılandırma

`src/main/resources/application.yml` içindeki başlıca ayarlar:

| Anahtar | Varsayılan | Açıklama |
|---|---|---|
| `server.port` | `8080` | HTTP portu |
| `management.endpoints.web.exposure.include` | `health,prometheus` | Açılan Actuator uçları |
| `logging.structured.format.console` | `ecs` | Konsol loglarının ECS JSON biçimi |
| `txguard.threat-intel.path` | `classpath:threat-intel.json` | Tehdit istihbaratı dosyası |
| `txguard.velocity.window-seconds` | `60` | Hız kuralı penceresi (saniye) |
| `txguard.velocity.max-attempts` | `5` | `VELOCITY_ANOMALY` için gereken deneme sayısı |
| `txguard.student-id` | `${STUDENT_ID:ESOF401}` | `GET /health` yanıtındaki `studentId` |

Ortam değişkenleri için şablon `.env.example` dosyasındadır. Değerler ortam değişkeni olarak verilir:

```bash
STUDENT_ID=20251234 mvn spring-boot:run
```

Gerçek `.env` dosyası `.gitignore` ile dışlanmıştır ve repoya commit edilmez. Docker Compose eklendiğinde `.env` dosyası doğrudan Compose tarafından okunacaktır.

## Testler

```bash
mvn test
```

Testler dış servis gerektirmez; `threat-intel.json` sınıf yolundan okunur. Kapsam:

- 6 kural sınıfı için birim testleri
- Adres normalizasyonu ve karar bantları
- `TxEvaluationService`: puanlama, veto, tek ve birleşik bulgular, doğrulama katmanı
- MockMvc ile 4 endpoint (`/health`, `POST /api/tx/evaluate`, `GET` ve `POST /api/watchlist`)

## Tehdit istihbaratı

`src/main/resources/threat-intel.json` iki liste içerir: `blacklist` (kara liste) ve `verifiedProtocols` (doğrulanmış protokoller). Uygulama açılışta dosyayı yükler, adresleri küçük harfe çevirir ve doğrular. Geçersiz adres varsa uygulama başlamaz.

Dosyadaki kayıtlar yerel ve sentetiktir (ör. `Known Wallet Drainer (Local Threat Intel)`). Gerçek zamanlı bir tehdit akışı değildir.

## Proje yapısı

```text
.
├── docs/                              # Mimari ve planlama raporu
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
├── pom.xml
└── README.md
```

## Bilinen sınırlamalar

- **Watchlist kalıcı değildir:** Kayıtlar bellekte tutulur. Uygulama yeniden başlatıldığında çalışma anında eklenen adresler silinir; yalnızca `threat-intel.json` içeriği kalır.
- **Watchlist kimlik doğrulaması yoktur:** `POST /api/watchlist` ucu demo kolaylığı için açıktır. Servis yalnızca `localhost` veya Docker iç ağından kullanılmalıdır. İnternete açık bir ortamda kimlik doğrulama eklenmelidir.
- **Silme ve güncelleme ucu yoktur:** Yalnızca listeleme ve ekleme uçları vardır.
- **Zincir üstü veri okunmaz:** Adres, bakiye veya sözleşme doğrulaması harici bir RPC ile yapılmaz. Tüm analiz yerel dosya ve kurallarla çalışır.
- **Tehdit listesi yereldir:** Kara liste ve doğrulanmış protokol listesi gerçek zamanlı bir kaynaktan gelmez.

## Güvenlik

- Repoda parola, API anahtarı veya erişim token'ı yoktur. `.env` dosyaları `.gitignore` ile dışlanmıştır. `.env.example` yalnızca örnek değer içerir.
- CI hattı eklendiğinde kimlik bilgileri GitHub Secrets ve `GITHUB_TOKEN` üzerinden kullanılacaktır.
- Bir güvenlik açığı veya yanlış yapılandırma bulursanız lütfen bir issue açın.

## Yol haritası

- **2. Hafta:** Multi-stage `Dockerfile`, `.dockerignore`, `docker-compose.yml` (`app` servisi `build: .` ile derlenir; GHCR imajı isteğe bağlı `image:` alanıyla kullanılabilir) ve GitHub Actions `ci.yml` (Build → Test → Package + GHCR push).
- **3. Hafta:** Prometheus + Grafana (scrape, en az 2 panelli dashboard, alarm kuralı), Grafana Alloy + Loki ile loglama (bonus), `scripts/traffic.sh` ve kanıt ekran görüntüleri.
- **4. Hafta:** Final Word raporu (mimari diyagram, konfigürasyon açıklamaları, kanıtlar, sorunlar ve dersler) ve temiz klon ile tekrarlanabilirlik testi.
