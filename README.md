# Ders Çalışma

Kronometre, Pomodoro, uygulama kilitleme, kredi mağazası, rapor ve takvim içeren Android uygulaması (Kotlin + Jetpack Compose).

## APK almak (bilgisayarsız)
1. Bu depoyu GitHub'a yükle (main dalına).
2. Depoda **Actions** sekmesi → "APK derle" çalışır (yeşil tik çıkana kadar bekle, ~5 dk).
3. Çalışmanın içinde **Artifacts → ders-calisma-apk** dosyasını indir, zip'ten çıkan `app-debug.apk` dosyasını telefona at ve kur (Bilinmeyen kaynaklara izin ver).

## Android Studio ile
**File → Open** ile klasörü aç, telefonu bağla, ▶ bas.

## İlk açılışta
1. Bildirim izni → **İzin ver**.
2. "İzin gerekli" ekranı → kullanım erişimini aç, geri dön.
3. Uygulamalar sekmesinde **Servisi aç** → Erişilebilirlik'te Ders Çalışma'yı aç (kilit için).
   Android 13+ ta gri ise: Ayarlar → Uygulamalar → Ders Çalışma → ⋮ → **Kısıtlanmış ayarlara izin ver**.
4. Pil → Ders Çalışma → **Kısıtlama yok**.

## Nasıl çalışır
- Kronometre/Pomodoro çalışırken 1 saat = 5 kredi (1 dk ≈ 0,08). Pomodoroda molada kredi yok.
- Pomodoro başlarken ve bitince zil çalar.
- Her 1 saatte "Dersin başında mısın?" bildirimi; **Evet** → devam, 60 sn cevap yoksa süre durur.
- Kilitli uygulama açılırsa ana ekrana atılır; mağazada 1 kredi = 1 dk kullanım hakkı.
