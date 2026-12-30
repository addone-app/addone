<p align="center"><img src="docs/img/cover.jpg" alt="aDDone on a phone and a foldable" width="100%"></p>

# aDDone

Ad-free YouTube player for Android phones, tablets and Android TV. YouTube without ads: no ads before a video, no ads in the middle. Free, open source, no account needed.

**[Download the APK](https://github.com/addone-app/addone/releases/latest)** · Android 8 or newer · [По-русски](#youtube-без-рекламы-на-android)

## Why aDDone

- **Recovers faster when YouTube changes.** The part that opens videos (yt-dlp) updates on its own, so a fix doesn't have to wait for a new version of the app.
- **TV when you don't want to choose.** Open the TV tab and something is already on: news, science, cartoons, retro, music, sport. There's a schedule, and you swipe to switch channels.
- **A feed without an account.** Recommendations are built on your phone from what you watch. No Shorts in it.
- **Replies, not only new videos.** With an account, you're notified when someone answers your comment, and the video opens right at that reply. Quiet hours and a once-a-day digest are there too.
- **Plays on your TV, Chromecast or not.** Samsung and other TVs that support DLNA get up to 4K with HDR. There is nothing to install on the TV.
- **Made for foldables.** Set the phone down half-folded: video stays on top, controls move below.
- **Small things that add up:** sleep timer, even volume, a graph of the most replayed parts, screen lock against stray touches.

## What it does

- **No ads** before or in the middle of a video. Sponsor segments inside a video can be skipped too: it's a switch, off by default.
- **Background play.** Turn the screen off and keep listening, with controls on the lock screen and headphones.
- **Up to 4K**, with quality that adapts to your connection.
- **Picture-in-picture**, double-tap seek, hold for 2× speed (pull down to keep it), chapters, subtitles, audio tracks.
- **TV channels** with a schedule for the day. Hide the ones you don't watch, and add any author as a channel of your own.
- **Downloads** for watching offline.
- **Casting to a TV** over your Wi-Fi: DLNA TVs such as Samsung up to 4K, Chromecast up to 1080p. Pause, seek, volume and the next video are on your phone.
- **Android TV and Google TV:** the same app on your TV or box, run entirely from the remote.
- **Your account, if you want it:** subscriptions, likes, comments, Watch later.
- **17 languages:** English, Spanish, Portuguese, German, French, Italian, Polish, Turkish, Russian, Ukrainian, Kazakh, Uzbek, Hindi, Indonesian, Vietnamese, Japanese and Korean. Dark and light themes.

<p align="center"><img src="docs/img/menu.jpg" alt="Settings menu opens where you tap" width="49%"> <img src="docs/img/fold.jpg" alt="Half-folded phone: video on top, controls below" width="49%"></p>

<p align="center"><img src="docs/img/tv.jpg" alt="aDDone on Android TV, controlled with the remote" width="100%"></p>

## Install

1. Download `aDDone-….apk` from [Releases](https://github.com/addone-app/addone/releases/latest).
2. Open it. Android will ask to allow installs from your browser or file manager, so allow it once.
3. Google Play Protect may offer to scan the app. That's normal for apps outside the store.

**On Android TV or Google TV,** take `aDDone-…-tv.apk` from the same page. Move it to the TV on a USB stick or with a file-sending app from the TV's store, then open it in the TV's file manager. The same file fits 32-bit phones. Samsung and LG TVs don't run Android apps: cast to them from your phone.

New versions arrive inside the app: it checks when you open it and once a day, and updates when you tap **Update**. The app closes to install. When you open it again, Home shows what's new.

To check that an APK is ours, compare its signing certificate (`apksigner verify --print-certs`):

```
SHA-256: b5e24ccabad75a237cac0fbfe44bdd84db315958ab31034c2f23c6d219321e09
```

## Privacy

- aDDone collects nothing about you and has no servers of its own. The app talks to YouTube and Google, GitHub (updates) and, if you turn ad skipping on, SponsorBlock.
- Your sign-in is stored encrypted on your phone and is sent only to YouTube. Only what you watch while signed in goes to your YouTube history.
- Chromecast support uses Google's Cast library, which may send its own usage statistics to Google.
- SponsorBlock sees your IP address and a short hash prefix, not which video you watch.

## Good to know

- YouTube doesn't approve of third-party players. If you sign in, use a spare account.
- YouTube changes often, so a video may stop opening until the next update.

Something broke? [Open an issue](https://github.com/addone-app/addone/issues) and attach the log from **Settings → Activity log**. It lists the IDs of videos you watched, so look through it first. Links and network addresses are removed from it.

## Build it yourself

Kotlin, Jetpack Compose and Media3. You need JDK 21 and the Android SDK (API 36). Tests that rely on recorded YouTube responses are left out of this repository.

```
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

- `data/` talks to YouTube, keeps history and builds the feed. `assets/ytserver.py` runs yt-dlp on the phone.
- `player/` is playback, quality, downloads and casting.
- `res/raw/ytdlp` is the official [yt-dlp release](https://github.com/yt-dlp/yt-dlp/releases), unchanged.
- For TVs and 32-bit devices, build with `-Pabi=arm64-v8a,armeabi-v7a`.
- `ui/` is the interface. Text is written in Russian in the code and translated in `assets/lang/`, one file per language. If a phrase sounds wrong in yours, fix it there or open an issue. Comments are in Russian too.

## Licence and credits

aDDone is free software under the [GPL-3.0](LICENSE).

[yt-dlp](https://github.com/yt-dlp/yt-dlp) · [youtubedl-android](https://github.com/yausername/youtubedl-android) (GPL-3.0) · [SponsorBlock](https://sponsor.ajay.app) data (CC BY-NC-SA 4.0) · Inter and Fira Code fonts (OFL) · Frames in the pictures: *Big Buck Bunny*, *Sintel*, *Tears of Steel*, *Spring*, *Cosmos Laundromat*, © Blender Foundation and Blender Studio (CC BY)

aDDone is an independent project. It is not affiliated with YouTube or Google.

---

## YouTube без рекламы на Android

aDDone показывает ролики YouTube без рекламы на телефоне, планшете и Android TV: ни перед роликом, ни посреди него. Бесплатный плеер с открытым кодом, аккаунт не нужен. Приложение полностью на русском.

**[Скачать APK](https://github.com/addone-app/addone/releases/latest)** · Android 8 или новее

### Почему aDDone

- **Быстрее чинится, когда YouTube меняется.** Часть, которая открывает ролики (yt-dlp), обновляется сама, и исправление не ждёт новой версии приложения.
- **Телевизор, когда не хочется выбирать.** Откройте вкладку «Телевизор», и там уже что-то идёт: новости, наука, мультфильмы, ретро, музыка, спорт. Есть программа передач, каналы листаются свайпом. На праздники первым стоит новогодний канал, а круглый год — наши 90-е и нулевые.
- **Лента без аккаунта.** Рекомендации собираются на телефоне из того, что вы смотрите. Shorts в ней нет.
- **Ответы, а не только новые ролики.** Со входом придёт уведомление, когда ответят на ваш комментарий, и ролик откроется сразу на этом ответе. Есть тихие часы и сводка раз в день.
- **Показывает на телевизоре, даже если в нём нет Chromecast.** На Samsung и других телевизорах с DLNA — до 4K и HDR. Ставить на телевизор ничего не нужно.
- **Складные телефоны.** Поставьте телефон полусложенным: видео останется сверху, кнопки перейдут вниз.
- **Полезные мелочи:** таймер сна, ровная громкость, график самых пересматриваемых мест, блокировка экрана от случайных нажатий.

### Что умеет

- **Без рекламы** перед роликом и посреди него. Рекламу, которую автор вставил в сам ролик, тоже можно пропускать: это переключатель, сначала он выключен.
- **Звук в фоне.** Погасите экран и слушайте дальше, управление — на экране блокировки и в наушниках.
- **До 4K**, качество подстраивается под вашу сеть.
- **Картинка в картинке**, перемотка двойным касанием, скорость 2× удержанием (потяните вниз, и она останется), главы, субтитры, выбор языка звука.
- **Каналы телевизора** с программой на день. Ненужные можно скрыть, а любого автора — добавить своим каналом.
- **Загрузки**, чтобы смотреть без интернета.
- **На телевизор** через ваш Wi-Fi: телевизоры с DLNA, например Samsung, — до 4K, Chromecast — до 1080p. Пауза, перемотка, громкость и следующий ролик — с телефона.
- **Android TV и Google TV:** то же приложение на телевизоре или приставке, всё управление — с пульта.
- **Аккаунт по желанию:** подписки, лайки, комментарии, «Смотреть позже».
- **17 языков**, среди них русский, украинский, казахский и узбекский. Тёмная и светлая темы.

### Как установить

1. Скачайте `aDDone-….apk` со страницы [выпусков](https://github.com/addone-app/addone/releases/latest).
2. Откройте файл. Android спросит, можно ли ставить приложения из браузера или проводника: разрешите один раз.
3. Google Play Защита может предложить проверку. Для приложений не из магазина это обычно.

**На Android TV и Google TV** берите на той же странице файл `aDDone-…-tv.apk`. Перенесите его на телевизор флешкой или приложением для передачи файлов из магазина телевизора и откройте в проводнике. Этот же файл подходит 32-битным телефонам. Телевизоры Samsung и LG приложения Android не запускают: на них ролик отправляют с телефона.

Новые версии приходят в само приложение: оно проверяет их при открытии и раз в сутки, а ставит, когда вы нажмёте **«Обновить»**. На время установки приложение закрывается, а при следующем открытии показывает на «Главной», что нового.

### Личные данные

- aDDone ничего о вас не собирает, своих серверов у него нет. Приложение обращается к YouTube и Google, к GitHub за обновлениями и к SponsorBlock, если вы включили пропуск рекламы авторов.
- Вход хранится на телефоне в зашифрованном виде и отправляется только в YouTube. В историю YouTube попадает только то, что вы смотрите со входом.
- Для Chromecast используется библиотека Google, она может отправлять Google свою статистику.
- SponsorBlock видит ваш IP-адрес и короткую часть хеша, но не то, какой ролик вы смотрите.

### Что стоит знать

- YouTube не одобряет сторонние плееры. Если входите, лучше взять запасной аккаунт.
- YouTube часто меняется, поэтому ролик может не открываться до следующего обновления.

Что-то сломалось? [Напишите нам](https://github.com/addone-app/addone/issues), можно по-русски, и приложите журнал: **Настройки → Журнал работы**. В нём есть номера роликов, которые вы смотрели, так что сначала просмотрите его. Ссылки и сетевые адреса из журнала убраны.

aDDone — независимый проект, не связан с YouTube и Google. Лицензия — [GPL-3.0](LICENSE).
