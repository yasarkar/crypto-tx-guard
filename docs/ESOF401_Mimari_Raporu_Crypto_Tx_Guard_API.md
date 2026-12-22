# İSTANBUL YENİ NİŞANTAŞI ÜNİVERSİTESİ • ESOF401 FİNAL PROJESİ

## Crypto Tx Guard API: Proje Planlama ve Mimari Raporu

**From Code to Production: Java Spring Boot Tabanlı Web3 İşlem Risk Analizi Servisinin Paketlenmesi, Otomatik Dağıtımı ve Gözlemlenebilirliği**

| | |
|---|---|
| Ders ve Dönem | ESOF401 – Software Deployment and Maintenance (2026–2027) |
| Öğretim Üyesi | Volkan Abur, PhD, PMP |
| Öğrenci Adı / Soyadı | Yaşar KAR |
| Öğrenci Numarası | 20222022429 |
| Bölüm | Yazılım Mühendisliği |
| Ağırlık / Süre | 100 Puan (%40 Final) / 4 Hafta |
| Sürüm | v1.2 (düzeltmeler için bkz. Ek A ve Ek B) |

---

## 1. Projenin Amacı ve Ödev Gereksinimleriyle Örtüşmesi

Bu proje, **ESOF401 – Software Deployment and Maintenance** dersi kapsamında geliştirilecek küçük ölçekli, gerçekçi ve uçtan uca izlenebilir bir backend servisinin mimari yol haritasını sunar. Ödevin temel amacı büyük ve karmaşık bir yazılım yazmak değil; birkaç yüz satırlık çalışan bir uygulamayı endüstri standardı ücretsiz araçlarla paketlemek, sürekli entegrasyon/dağıtım (CI/CD) hattından geçirmek ve metrik, log ve sağlık kontrolleriyle gözlemlenebilir (observable) hale getirmektir.

Seçilen senaryo olan **Crypto Tx Guard API**, Web3 ekosisteminde işlem imzalanmadan hemen önce devreye giren bir **işlem güvenlik duvarı (pre-transaction firewall)** olarak tasarlanmıştır. Blockchain işlemleri geri döndürülemez olduğu için, cüzdan veya dApp istemcileri işlemi ağa göndermeden önce bu API'ye danışır; karşılığında **ALLOW**, **REVIEW** veya **BLOCK** kararı, 0–100 arası şeffaf bir güven skoru ve insan tarafından okunabilir risk gerekçeleri alır.

Sistemin harici bir RPC düğümüne, ücretli API anahtarına veya ayrı bir veritabanı konteynerine bağımlı olmadan **tamamen kendi içinde (offline-first / in-memory)** çalışması bilinçli bir mimari tercihtir. Bu sayede proje, ödevin en kritik kriterlerinden biri olan **tekrarlanabilirlik (reproducibility)** şartını %100 karşılar ve herhangi bir bilgisayarda `docker compose up` komutuyla sorunsuz ayağa kalkar.

| ESOF401 Değerlendirme Kriteri | Puan | Crypto Tx Guard API Kapsamında Karşılanma Biçimi |
|---|---|---|
| Uygulama ve GitHub Reposu | 10 | Java 21 + Spring Boot ile 4 endpoint, `/health` ucu, yapısal JSON loglama, JUnit 5 + MockMvc testleri ve açık `README.md`. |
| Araç Yapılandırması (3 faz × 15) | 45 | Docker & Compose (Packaging), GitHub Actions (CI/CD) ve Prometheus + Grafana (Monitoring) konfigürasyon dosyaları. |
| Uçtan Uca Gösterim (Demo) | 15 | Başarılı pipeline koşusu ve trafik script'i ile üretilen normal/riskli işlemlerin Grafana grafiklerine ve log ekranına yansıması. |
| Mimari Diyagram ve Konfigürasyon | 15 | Kod, metrik ve log akışını gösteren mimari diyagram ile kritik konfigürasyon satırlarının kendi cümlelerimizle açıklanması. |
| Araç Seçim Gerekçesi | 5 | Her fazda seçilen aracın aynı fazdaki bir alternatife göre (ör. GitHub Actions vs. Jenkins, Loki vs. ELK) 2–3 cümlelik kıyası. |
| Tekrarlanabilirlik ve Rapor Kalitesi | 10 | Sıfırdan `README.md` ile kurulum doğrulaması ve 10–15 sayfalık düzenli final `.docx` raporu. |
| Bonus: 4. Fazdan Ek Araç | +5 | Logging fazından **Grafana Loki** entegrasyonu (toplam puan 100 ile sınırlıdır). |

---

## 2. Kullanıcıdan Gelecek Veri ve API Sözleşmesi

Uygulama, ödev yönergesinde belirtilen 2–4 ana iş endpoint'i ve zorunlu sağlık kontrolü (`/health`) yapısına uyacak şekilde 4 temel HTTP ucu sunar. Tüm veri alışverişi JSON formatında yapılır ve Spring Validation (`@Valid`) ile giriş doğrulamasından geçirilir. Uygulamaya ulaşan tüm adresler, değerlendirmeye girmeden önce küçük harfe çevrilerek normalize edilir (bkz. §3, 1. katman).

| Method & Endpoint | İşlev ve Kullanıcıya Sunduğu Değer | Log ve Metrik Çıktısı |
|---|---|---|
| `POST /api/tx/evaluate` | İşlem detaylarını 4 katmanlı kural motorundan geçirir; karar, güven skoru ve gerekçeleri döner. | `ALLOW` (INFO), `REVIEW` (WARN), `BLOCK` (ERROR); karar ve ağ bazlı sayaçlar. |
| `GET /api/watchlist` | Aktif kara listede yer alan kötü niyetli adresleri (küçük harfli) ve tehdit etiketlerini listeler. | INFO logu ve toplam kara liste büyüklüğü (Gauge). |
| `POST /api/watchlist` | Çalışma anında kara listeye yeni bir şüpheli adres eklenmesini sağlar. Adres doğrulanır ve küçük harfe çevrilerek eklenir. | WARN logu (güvenlik listesi güncellendi); canlı demo senaryosu üretir. |
| `GET /health` | Uygulama durumunu, aktif kural sayısını ve kanıt için öğrenci kimlik bilgisini döner. | HTTP 200 sağlık yanıtı; rapor ekran görüntüleri için doğrulama noktası. |

### 2.1. Örnek İstemci İsteği (Request Payload)

Bir cüzdan veya dApp istemcisinin `POST /api/tx/evaluate` ucuna gönderdiği işlem isteği; gönderen ve hedef EVM adreslerini (`0x` + 40 hex karakter), ağı, işlem tutarını (USD eşdeğeri) ve isteğe bağlı EVM `calldata` hex verisini içerir:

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

### 2.2. Örnek Sistem Yanıtı (Response Payload)

Servis, ham işlem verisini zenginleştirerek doğrudan aksiyon alınabilir bir güvenlik yanıtı üretir. `triggeredRules` dizisi yalnızca §3.1 tablosunda tanımlı sinyal kodlarını içerir:

```json
{
  "evaluationId": "txg-9f2a4c1b",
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
  "evaluatedAt": "2026-12-21T15:35:00Z"
}
```

### 2.3. Watchlist Uçları ve Bilinen Sınırlamalar

`GET /api/watchlist`, bellekteki kara listeyi `address` (küçük harfli, `0x` + 40 hex karakter) ve `label` (tehdit etiketi) alanlarıyla döner. `POST /api/watchlist` gövdesi `address` (zorunlu) ve `label` (isteğe bağlı) alanlarını içerir. Adres, §3'teki 1. katmanın kurallarıyla doğrulanır ve küçük harfe çevrilerek eklenir; geçersiz adres `400 Bad Request` ile reddedilir. Aynı adres ikinci kez eklenmez; mevcut kayıt ve etiketi korunur, istek başarılı sayılır.

Watchlist için bilinen ve bilinçli kabul edilen sınırlamalar:

- **Bellekte tutulur, kalıcı değildir:** Kayıtlar bir veritabanına yazılmaz. Uygulama yeniden başlatıldığında çalışma anında eklenen adresler silinir ve yalnızca `threat-intel.json` içeriği kalır. Bu durum, §1'de açıklanan offline-first ve tekrarlanabilirlik tercihinin sonucudur.
- **Kimlik doğrulaması yoktur:** `POST /api/watchlist` ucu demo ve canlı gösterim kolaylığı için açık bırakılmıştır. Servis yalnızca `localhost` / Docker iç ağından erişilebilir olacak şekilde yayınlanır. İnternete açık bir ortamda kullanılacaksa kimlik doğrulama ve yetkilendirme eklenmelidir.
- **Adres normalizasyonu zorunludur:** Kara liste hem `threat-intel.json` dosyasından yüklenirken hem de API üzerinden eklenirken adresler küçük harfe çevrilir. Böylece `0xDEAD...BEEF` ile `0xdead...beef` aynı kayıt kabul edilir ve büyük/küçük harf farkıyla kural atlatılamaz.
- **Silme ve güncelleme ucu yoktur:** Ödev kapsamındaki 2–4 iş ucu sınırına uymak için yalnızca listeleme ve ekleme uçları sunulur.

---

## 3. Gelen Veriyi Değerlendirme Aşamaları ve Güven Skoru Modeli

Gelen işlem verisine anlam ve değer yükleyen çekirdek yapı, **4 katmanlı Zenginleştirme ve Kural Motoru (Enrichment & Rule Engine)** olarak kurgulanmıştır. İşlem `POST /api/tx/evaluate` ucuna ulaştığında aşağıdaki sırayla işlenir:

1. **Giriş, Format Doğrulaması ve Adres Normalizasyonu (Validation):** Adresler önce baştaki/sondaki boşluklardan arındırılır ve küçük harfe (`Locale.ROOT`) çevrilir; ardından `^0x[a-f0-9]{40}$` kalıbına uygunlukları kontrol edilir. EIP-55 karma (checksum) yazımıyla gönderilen adresler de geçerlidir; değerlendirmenin geri kalanında ve tüm karşılaştırmalarda yalnızca normalize edilmiş küçük harfli biçim kullanılır. Ayrıca tutarın negatif olmadığı ve desteklenen bir ağın (`ethereum`, `arbitrum`, `base`, `polygon`) seçildiği kontrol edilir. Geçersiz istekler puanlamaya girmeden `400 Bad Request` ve WARN logu ile reddedilir.

2. **Yerel Tehdit ve Güven İstihbaratı (Address Intelligence):** Uygulama açılışında `threat-intel.json` dosyasından belleğe yüklenen iki liste sorgulanır: bilinen kötü niyetli adresler (Blacklist / Drainers) ve doğrulanmış protokoller (Verified Allowlist — ör. Uniswap Router, Aave Pool, USDC kontratı). Her iki liste de yüklenirken adresler küçük harfe çevrilir; böylece 1. katmandan geçen normalize adresle karşılaştırma bire bir eşleşme ile yapılır. Kara liste çalışma anında `POST /api/watchlist` ile büyütülebilir (bkz. §2.3). Böylece ham hex adreslere kimlik kazandırılır.

3. **EVM İşlem Niyeti Çözümleme (`calldata` Function Selector Analizi):** EVM işlemlerinde `calldata` verisinin ilk 4 byte'ı çağrılan akıllı sözleşme fonksiyonunu belirler. Motor, harici bir RPC çağrısı yapmadan şu kritik imzaları doğrudan çözer: `0xa9059cbb` (standart `transfer`), `0x095ea7b3` (`approve` — parametre sonu `MAX_UINT256` ise sınırsız onay tespiti; sinyal kodu `UNLIMITED_ERC20_APPROVAL`) ve `0xa22cb465` (tüm NFT koleksiyonuna yetki veren `setApprovalForAll`; sinyal kodu `NFT_FULL_APPROVAL`). Bu katmanın ürettiği sinyaller yalnızca `CalldataIntentRule` sınıfına aittir (§3.1).

4. **Bağlamsal Kurallar ve Hız Analizi (Context & Velocity Engine):** Yüksek tutar eşikleri, `0x000...000` (zero/burn address) veya kendi kendine transfer hataları kontrol edilir. Ayrıca bellek içinde (`ConcurrentHashMap<String, Deque<Instant>>`) her gönderen adres için 60 saniyelik kayan pencere (sliding window) tutularak bot veya cüzdan boşaltma (drain) amaçlı peş peşe işlem denemeleri yakalanır. Değerlendirilen istek de pencereye dahil edilir: aynı gönderen adresten son 60 saniye içindeki 5. istek (ve sonrası) `VELOCITY_ANOMALY` sinyalini üretir. Pencereden düşen eski zaman damgaları her istekte temizlenir.

### 3.1. Güven Skoru (`trustScore`) Hesaplama Tablosu

Puanlama 100 (tam güven) başlangıç değeriyle açılır. Tetiklenen her risk bulgusu ağırlığına göre puan düşürür; doğrulanmış protokol etkileşimleri ise (kara liste eşleşmesi yoksa) sınırlı bir güven bonusu ekler. Kritik tehditlerde diğer kurallardan bağımsız çalışan bir **Veto (Hard-Stop)** mekanizması uygulanır. Her sinyal kodunun tek bir sahibi vardır: aşağıdaki tabloda her sinyal kodu yalnızca bir kural sınıfı tarafından üretilir.

| Kural Sınıfı | Sinyal Kodu | Puan Etkisi | Teknik Gerekçe |
|---|---|---|---|
| `BlacklistRule` | `BLACKLISTED_DESTINATION` | Veto → 0 | Hedef adres kara listede; diğer sinyallere bakılmaksızın doğrudan `BLOCK`. |
| `CalldataIntentRule` | `NFT_FULL_APPROVAL` | −50 | `setApprovalForAll` çağrısı tüm NFT koleksiyonunu riske atar. |
| `CalldataIntentRule` | `UNLIMITED_ERC20_APPROVAL` | −40 | `approve` içinde `MAX_UINT256` ile sınırsız harcama izni verilmesi. |
| `HighValueRule` | `HIGH_VALUE_CRITICAL` | −35 | 50.000 USD üzeri yüksek finansal maruziyet. |
| `HighValueRule` | `HIGH_VALUE` | −20 | 10.000 USD üzeri (ve 50.000 USD'yi aşmayan) yüksek finansal maruziyet. |
| `VelocityRule` | `VELOCITY_ANOMALY` | −35 | Aynı gönderen cüzdandan son 60 saniye içinde 5 ve üzeri işlem denemesi (bu istek dahil). |
| `SelfOrZeroTransferRule` | `SELF_OR_ZERO_TRANSFER` | −25 | Gönderen ve alıcının aynı olması veya `0x000...000` adresine gönderim. |
| `VerifiedProtocolRule` | `VERIFIED_PROTOCOL` | +15 (tavan 100) | Hedef adresin doğrulanmış protokol listesinde yer alması. |

**Ağırlık kararlarının gerekçesi:**

- `VELOCITY_ANOMALY` ağırlığı **−35**'tir. Böylece kural tek başına tetiklendiğinde puan 65 olur ve karar `REVIEW` bandına düşer. (−30 olsaydı puan 70 ile `ALLOW` bandında kalırdı ve kural tek başına hiçbir karar değişikliği üretmezdi.)
- `VERIFIED_PROTOCOL` bonusu yalnızca başka bir bulgu puanı düşürdüğünde etkili olur; çünkü puan 100'den başlar ve tavan 100'dür (ör. `HIGH_VALUE` + `VERIFIED_PROTOCOL` = 95).
- `HIGH_VALUE_CRITICAL` ve `HIGH_VALUE` aynı anda tetiklenmez; 50.000 USD üzeri işlemde yalnızca `HIGH_VALUE_CRITICAL` üretilir.

**Karar bantları ve tek sinyalle erişilebilirlik:** Hesaplanan nihai `trustScore` üç karar bandına eşlenir ve doğrudan gözlemlenebilirlik seviyelerini belirler: **70–100 → `ALLOW` (INFO logu)**, **40–69 → `REVIEW` (WARN logu)** ve **0–39 → `BLOCK` (ERROR logu)**.

| Karar | Bant | Tek sinyalle bu karara götüren bulgular |
|---|---|---|
| `ALLOW` | 70–100 | `HIGH_VALUE` (80), `SELF_OR_ZERO_TRANSFER` (75), temiz işlem (100) |
| `REVIEW` | 40–69 | `VELOCITY_ANOMALY` (65), `HIGH_VALUE_CRITICAL` (65), `UNLIMITED_ERC20_APPROVAL` (60), `NFT_FULL_APPROVAL` (50) |
| `BLOCK` | 0–39 | `BLACKLISTED_DESTINATION` (veto → 0) veya en az iki bulgunun birleşimi (ör. `UNLIMITED_ERC20_APPROVAL` + `VELOCITY_ANOMALY` = 25; `NFT_FULL_APPROVAL` + `HIGH_VALUE` = 30) |

`scripts/traffic.sh` bu dağılıma göre kurgulanır: `ALLOW` için temiz işlem veya tek başına `HIGH_VALUE`/`SELF_OR_ZERO_TRANSFER`, `REVIEW` için `UNLIMITED_ERC20_APPROVAL` ya da aynı gönderenden hızlı ardışık istekler, `BLOCK` için kara listeli hedef ya da birden fazla bulgunun birleşimi kullanılır.

### 3.2. Sürdürülebilir Yazılım Tasarımı (Strategy Pattern)

Dersin **Maintenance (Bakım)** boyutunu güçlendirmek amacıyla kurallar tek bir karmaşık servis metodu yerine `RiskRule` arayüzünü uygulayan bağımsız Spring bileşenleri olarak yazılacaktır: `BlacklistRule`, `CalldataIntentRule`, `HighValueRule`, `SelfOrZeroTransferRule`, `VelocityRule` ve `VerifiedProtocolRule` (**6 kural sınıfı**). `TxEvaluationService` kurucusuna `List<RiskRule>` otomatik enjekte edilir. Her kural sınıfı yalnızca §3.1 tablosunda kendi satırında listelenen sinyal kodunu üretir; kural sınıfı ile sinyal kodu arasındaki eşleme bu tabloyla tek yerde tanımlıdır. Bu sayede yeni bir kural eklemek mevcut kodu değiştirmeyi gerektirmez (Open/Closed Principle) ve her kural JUnit 5 ile tek başına izole olarak test edilebilir.

---

## 4. Kullanılacak Teknoloji Yığını ve Araç Seçim Gerekçeleri

Ödev yönergesinde belirtilen 5 yaşam döngüsü fazından **3 zorunlu faz + 1 bonus faz** seçilmiştir. Seçilen araçların tamamı ücretsiz, açık kaynaklı ve 8 GB RAM'li standart bir bilgisayarda rahatça çalışacak hafifliktedir.

| Yaşam Döngüsü Fazı | Seçilen Teknoloji / Araç | Projede Kullanım Amacı ve Alternatife Göre Gerekçesi |
|---|---|---|
| Uygulama & Test | Java 21, Spring Boot 3.4+, Maven, JUnit 5, MockMvc | Spring Boot Actuator, Micrometer ve yerleşik yapısal JSON loglama (`logging.structured.format.console=ecs`) desteğiyle gözlemlenebilirlik gereksinimlerini doğal olarak karşılar. |
| 1. Packaging (Zorunlu) | Docker & Docker Compose | Multi-stage `Dockerfile` ile küçük runtime imajı (`eclipse-temurin:21-jre-alpine`) üretir; tüm yığını tek `docker compose up` komutuyla aynı ağda ayağa kaldırır. `docker-compose.yml` içinde `app` servisinin imajı `build: .` ile yerel `Dockerfile`'dan derlenir; CI hattının GHCR'ye push ettiği imaj (`ghcr.io/<kullanici>/crypto-tx-guard:latest`) `image:` alanına yazılarak da kullanılabilir. Listede paketleme fazının tek aracı Docker'dır; alternatif olarak Podman da kabul edilir, ancak Docker Compose'un tek komutla çoklu servis orkestrasyonu ve ödevdeki örneklerle uyumu nedeniyle Docker seçilmiştir. |
| 2. Deployment / CI-CD (Zorunlu) | GitHub Actions (+ GHCR) | Jenkins'e kıyasla ayrı bir otomasyon sunucusu kurma ve yönetme yükü olmadan doğrudan repo içinden YAML ile çalışır; public repolarda tamamen ücretsizdir ve `GITHUB_TOKEN` ile GHCR'ye imaj push etmeyi kolaylaştırır. |
| 3. Monitoring (Zorunlu) | Prometheus + Grafana | Ödev kuralına göre birlikte tek izleme aracı sayılır. Prometheus `/actuator/prometheus` ucunu tarar; Grafana ise provisioning ile hazır gelen dashboard panellerini ve hata oranı alarm kuralını sunar. |
| 4. Logging (Bonus +5) | Grafana Loki (+ Grafana Alloy) | ELK Stack veya Graylog'a kıyasla çok daha düşük bellek tüketir (16 GB RAM gerektirmez) ve halihazırda kurulu olan Grafana arayüzüne doğrudan veri kaynağı olarak bağlanıp level bazlı log filtrelemesi sunar. Log toplama ajanı olarak Promtail yerine **Grafana Alloy** seçilmiştir: Promtail 2 Mart 2026'da kullanım ömrünü (EOL) tamamladı ve artık bakım/güncelleme almıyor; Alloy ise Grafana Labs'in Promtail ve Grafana Agent'ın yerine geçen, OpenTelemetry Collector tabanlı tek toplayıcısıdır. Alloy, Docker konteynerlerinin ECS JSON loglarını tek yapılandırma dosyasıyla (`config.alloy`) okuyup Loki'ye gönderir; mevcut Promtail yapılandırmaları `alloy convert` komutuyla dönüştürülebilir. |

> Not: Promtail'in 2 Mart 2026'da kullanım ömrünü tamamladığı bilgisi Grafana'nın resmî dokümanına dayanır: Grafana Alloy dokümantasyonu, "Migrate from Promtail to Grafana Alloy" (grafana.com/docs/alloy/latest/set-up/migrate/from-promtail).

Tüm yığın 5 servisten oluşur: `app`, `prometheus`, `grafana`, `loki` ve `alloy`.

---

## 5. Hedef Proje Klasör Yapısı

Uygulama kodu, testler, konteyner tanımları, CI/CD iş akışı, gözlemlenebilirlik konfigürasyonları ve trafik üretim script'i tek bir public GitHub deposunda aşağıdaki düzenli hiyerarşiyle tutulacaktır:

```text
esof401-crypto-tx-guard/
├── .github/
│   └── workflows/
│       └── ci.yml   # Build -> Test (mvn test) -> Docker Build (+ GHCR push)
├── src/
│   ├── main/
│   │   ├── java/com/esof401/txguard/
│   │   │   ├── TxGuardApplication.java
│   │   │   ├── controller/   # TxEvaluationController, WatchlistController, HealthController
│   │   │   ├── model/   # Request/Response DTO'ları, Decision enum, RuleFinding
│   │   │   ├── rules/   # RiskRule arayüzü + 6 bağımsız kural bileşeni
│   │   │   └── service/   # TxEvaluationService, ThreatIntelStore, VelocityTracker
│   │   └── resources/
│   │       ├── application.yml   # Actuator, Prometheus ve JSON log ayarları
│   │       └── threat-intel.json   # Yerel kara liste ve doğrulanmış protokol listesi (küçük harfli adresler)
│   └── test/
│       └── java/com/esof401/txguard/   # Kural birim testleri ve MockMvc endpoint testleri
├── monitoring/
│   ├── prometheus/
│   │   └── prometheus.yml   # app:8080/actuator/prometheus scrape konfigürasyonu
│   ├── loki/
│   │   └── loki-config.yml   # Loki depolama ve şema ayarları
│   ├── alloy/
│   │   └── config.alloy   # Docker konteyner JSON loglarını toplayıp Loki'ye gönderen ajan
│   └── grafana/
│       └── provisioning/
│           ├── datasources/   # Prometheus ve Loki otomatik veri kaynağı tanımları
│           └── dashboards/   # Hazır dashboard JSON (başlıkta ad/öğrenci no)
├── scripts/
│   └── traffic.sh   # Normal (ALLOW), şüpheli (REVIEW) ve engelli (BLOCK) trafik
├── Dockerfile   # Multi-stage Maven build + Temurin 21 JRE Alpine
├── docker-compose.yml   # app (build: . veya GHCR imajı), prometheus, grafana, loki, alloy orkestrasyonu
├── .dockerignore
├── .env.example   # Ortam değişkeni şablonu (gerçek parola/token içermez)
├── pom.xml
└── README.md   # Sıfırdan kurulum, çalıştırma, test ve bilinen sınırlamalar kılavuzu
```

---

## 6. 4 Haftalık Uygulama ve Teslim Yol Haritası

Ödev yönergesinde önerilen 4 haftalık çalışma takvimi, her aşamanın bir önceki katmanı doğrulayarak ilerlemesi prensibiyle şu şekilde planlanmıştır:

| Hafta | Aşama | Yapılacak Teknik İşler ve Doğrulama Kriteri |
|---|---|---|
| 1. Hafta | Uygulama ve Otomatik Testler | Public GitHub reposunun açılması; Spring Boot projesinin kurulması; 4 endpoint, `threat-intel.json`, **6 kural sınıfı**, adres normalizasyonu, yapısal JSON loglama ve JUnit 5 + MockMvc testlerinin tamamlanıp `mvn test` ile doğrulanması. |
| 2. Hafta | Docker Paketleme ve GitHub Actions CI/CD | Multi-stage `Dockerfile` ve `.dockerignore` yazımı; yerelde imajın çalıştırılması. `.github/workflows/ci.yml` ile Build → Test → Package (+ GHCR push) hattının kurulup yeşil (başarılı) koşunun alınması. `docker-compose.yml` içindeki `app` servisinin imaj kaynağının (`build: .` veya GHCR imajı) netleştirilmesi. |
| 3. Hafta | Gözlemlenebilirlik Yığını ve Trafik Üretimi | `docker-compose.yml` ile tüm servislerin bağlanması (`app`, `prometheus`, `grafana`, `loki`, `alloy`); Prometheus scrape doğrulaması; Grafana provisioning (en az 2 panel + alert kuralı) ve Grafana Alloy'un topladığı logların Loki'de level bazlı filtrelenmesinin kurulması. `traffic.sh` ile canlı veri akışının doğrulanması. |
| 4. Hafta | Tekrarlanabilirlik Testi ve Final Raporu | Uygulamayı, seçilen araçları ve kod/metrik/log akışını gösteren mimari diyagramın çizilmesi; reponun temiz bir klasöre klonlanıp yalnızca `README.md` adımlarıyla ayağa kaldırılması; ad/öğrenci numarası görünür kanıt ekran görüntülerinin toplanması; 10–15 sayfalık `.docx` raporunun teslim edilmesi. |

---

## 7. Güvenlik, Kanıt ve Final Teslim Kontrol Listesi

Projenin değerlendirme sürecinde puan kaybı yaşamaması ve olası kısa sözlü kontrolde (live check) sorunsuz savunulabilmesi için teslim öncesinde şu kontroller mutlaka tamamlanmalıdır:

- **Gizli Veri Güvenliği:** Repoya hiçbir parola, API anahtarı veya erişim token'ı commit edilmeyecektir. Gerekli tüm değerler ortam değişkenleri (`.env.example`) veya GitHub Secrets (`GITHUB_TOKEN`) üzerinden yönetilecektir.
- **Bilinen Sınırlamalar:** Watchlist verisinin bellekte tutulduğu, uygulama yeniden başlatıldığında çalışma anında eklenen adreslerin silindiği ve `POST /api/watchlist` ucunun kimlik doğrulaması istemediği `README.md` ile final raporunda açıkça yazılacaktır. Bu davranışlar hata değil, offline-first ve tekrarlanabilirlik tercihinin bilinçli sonucu olarak açıklanacaktır.
- **Kimlik Kanıtı (Evidence):** GitHub Actions koşusu, Grafana dashboard'u (başlıkta ad ve öğrenci numarası), Prometheus Targets (`UP`) ve Loki log araması ekran görüntülerinde öğrenci adı veya numarası açıkça görünür olacaktır.
- **Final Word Raporu Formatı:** Kapak sayfası (ad, soyad, öğrenci no, bölüm ve puanlama tablosu) ile birlikte kapak ve ekler hariç 10–15 sayfa uzunluğunda hazırlanacak ve `Name_Surname_StudentID_ESOF401_Final.docx` biçiminde adlandırılacaktır. Bu 10–15 sayfa hedefine mimari diyagram, konfigürasyon açıklamaları, ekran görüntüleri ile sorunlar ve dersler bölümü eklendiğinde ulaşılacaktır.
- **Yapay Zekâ ve Sorun/Çözüm Bildirimi:** Kurulum sırasında karşılaşılan teknik problemler (ör. Docker ağ adlandırması, Prometheus hedef yolu) ve çözümleri kısa bir bölümde özetlenecek; kavram anlama veya hata ayıklama amaçlı alınan yapay zekâ desteği raporda şeffaf biçimde belirtilecektir.

**Sonraki Adım:** Bu mimari plan (v1.2) onaylandıktan sonra 1. Hafta aşamasına geçilerek Spring Boot projesinin `pom.xml` dosyası, `application.yml` yapılandırması, `threat-intel.json` veri seti ve çekirdek kural motoru sınıfları adım adım oluşturulacaktır.

---

## Ek A. Revizyon Notu (v1.1)

v1.1'de analiz sonucu belirlenen beş nokta raporun tamamında tutarlı hale getirilmiştir:

| # | Düzeltme | Değişen bölümler |
|---|---|---|
| 1 | **Hız kuralı ağırlığı:** `VELOCITY_ANOMALY` −30 → **−35**. Kural artık tek başına `REVIEW` bandına düşürür (65 puan). Değerlendirilen isteğin sayıma dahil olduğu ve eski kayıtların temizlendiği yazıldı. | §3 (4. katman), §3.1 |
| 2 | **Adres normalizasyonu:** Tüm adresler karşılaştırmadan önce kırpılır ve küçük harfe çevrilir; `threat-intel.json` ve watchlist kayıtları da küçük harfle tutulur. Böylece büyük/küçük harf farkıyla kara liste atlatılamaz. | §2, §2.3, §3 (1. ve 2. katman), §5 |
| 3 | **Kural ve sinyal adlarının birleştirilmesi:** Kural sınıfı ↔ sinyal kodu eşlemesi tek tabloda toplandı. `SELF_OR_ZERO_TRANSFER` için ayrı `SelfOrZeroTransferRule` sınıfı eklendi (5 → **6 kural sınıfı**). Örnek yanıttaki `HIGH_VALUE_TRANSFER` adı `HIGH_VALUE` olarak düzeltildi; tek sinyalle karar bantları tablosu eklendi. | §2.2, §3.1, §3.2, §5, §6 |
| 4 | **Promtail yerine Grafana Alloy:** Promtail 2 Mart 2026'da kullanım ömrünü tamamladı (EOL). Log toplama ajanı Grafana Alloy olarak değiştirildi; `monitoring/alloy/config.alloy` yapısı ve 5 servisli compose tanımı güncellendi. | §4, §5, §6 |
| 5 | **Watchlist sınırlamaları:** Watchlist'in bellekte tutulduğu, yeniden başlatmada silindiği, `POST /api/watchlist` ucunun kimlik doğrulaması istemediği ve silme/güncelleme ucu olmadığı açıkça yazıldı. | §2, §2.3, §7 |

---

## Ek B. Revizyon Notu (v1.2)

v1.2'de plandaki dört küçük boşluk kapatılmıştır:

| # | Düzeltme | Değişen bölümler |
|---|---|---|
| 1 | **Mimari diyagram haftalık plana eklendi:** 4. Hafta'ya, uygulamayı, seçilen araçları ve kod/metrik/log akışını gösteren mimari diyagramın çizimi iş olarak yazıldı. | §6 |
| 2 | **Compose imaj kaynağı belirtildi:** `app` servisi `build: .` ile yerelde derlenir; isteğe bağlı olarak GHCR'ye push edilen imaj `image:` alanına yazılabilir. | §4, §5, §6 |
| 3 | **Docker alternatif kıyası eklendi:** Podman'dan kısaca söz edildi ve Docker'ın neden seçildiği açıklandı. | §4 |
| 4 | **Word sayfa hedefi yazıldı:** 10–15 sayfalık hedefe mimari diyagram, konfigürasyon açıklamaları ve ekran görüntüleri eklendiğinde ulaşılacağı belirtildi. | §7 |
