# Filctoll

Android-app egyetemistáknak. Az órarended alapján **magától követi, hogy ott voltál-e az órákon**
(a telefon helyadataiból), számolja, hányszor hiányozhatsz még tárgyanként, és nyilvántartja a
**ZH-eredményeidet**. Az órarend jöhet a Neptunból (iCal-link), `.ics` fájlból, a telefon
naptárából, vagy **kézzel is összerakható** az appban.

- Android-azonosító és kód csomagneve: `hu.filctoll`
- Android 8.0+ (minSdk 26), target/compile SDK 36
- Felület, kódkommentek és commitüzenetek: **magyarul**
- Minden adat a telefonon marad; a helymérésekből csak a helyszíntől mért távolság kerül mentésre

---

## Tartalom

1. [Funkciók](#funkciók)
2. [Képernyők](#képernyők)
3. [Első lépések](#első-lépések)
4. [Órarend-források](#órarend-források)
5. [Kézi tárgyak és órarend](#kézi-tárgyak-és-órarend)
6. [ZH-eredmények](#zh-eredmények)
7. [Hogyan dönti el, hogy ott voltál?](#hogyan-dönti-el-hogy-ott-voltál)
8. [Hiányzási statisztika](#hiányzási-statisztika)
9. [Helyszínek](#helyszínek)
10. [PC-s nézet](#pc-s-nézet)
11. [Mentés és export](#mentés-és-export)
12. [Frissítés az appban](#frissítés-az-appban)
13. [Kódszerkezet](#kódszerkezet)
14. [Adattárolás](#adattárolás)
15. [Fejlesztés](#fejlesztés)

---

## Funkciók

- **Automatikus jelenlétkövetés** helyméréssel és geofence-szel. Óra után értesítésben
  rákérdez („Ott voltam” / „Hiányoztam”), ha hiányzást vagy bizonytalan helyzetet észlel.
- **Hiányzási korlátok tárgyanként**: mennyi hiányzás fér még bele, és jelzi, ha az összes
  hátralévő órát kihagyhatod (megvan az elegendő jelenlét).
- **Napok nézet**: hányszor hagyhatsz ki még egy egész napot.
- **Kézi tárgyak és órarend**: tárgy felvétele, szerkesztése és törlése, heti órák napra,
  időpontra, helyszínnel, akár **2, 3 vagy 4 hetente ismétlődve**. Ezek is részt vesznek a
  hiányzáskövetésben.
- **ZH-eredmények**: elért és maximális pontszám, százalék, tárgyankénti összesítés,
  tárgy szerinti szűrés legördülő listával.
- **Órarend importálása** Neptun iCal-linkről, `.ics` fájlból vagy a telefon naptárából.
- **Követési idősáv**: csak a megadott napokon és órákban mér (akkumulátorkímélés).
- **PC-s nézet**: az adatok megnyithatók a gép böngészőjéből ugyanazon a Wi-Fi-n.
- **Mentés / visszatöltés** JSON-ban, **CSV-export** Excelhez.
- **Frissítés az appon belül** a GitHub-repó Releases oldaláról.

## Képernyők

Alsó navigáció négy füllel ([AppRoot.kt](app/src/main/java/hu/filctoll/ui/AppRoot.kt)).
A felső sávban: PC-s nézet, kézi szinkronizálás és **fogaskerék a Beállításokhoz**.

| Fül | Fájl | Tartalom |
|---|---|---|
| **Áttekintés** | `ui/HomeScreen.kt` | Beállítókártya (engedélyek, órarend, követés kapcsolója), figyelmeztetések (hiányzó helyszín, jelöletlen visszamenőleges órák), *Megerősítésre vár* lista, *Ma* és *Közelgő* órák. |
| **Naptár** | `ui/CalendarScreen.kt`, `ui/HistoryScreen.kt` | Szegmentált váltó: **Hónap** (havi rács színes állapotjelzőkkel, a kiválasztott nap órái) és **Napló** (minden óra időrendben, a visszamenőleges órák jelölése). |
| **Tárgyak** | `ui/SubjectsScreen.kt`, `ui/ManualSubjectsUi.kt` | Szegmentált váltó: **Tárgyak** (hiányzás / korlát tárgyanként), **Napok** (kihagyható napok), **Órarend** (a kézi tárgyak heti órarendje). „Új tárgy” gomb, típusszűrő chipek (előadás / gyakorlat / labor / egyéb). |
| **ZH-k** | `ui/ExamsScreen.kt` | ZH-eredmények tárgyanként csoportosítva, folyamatjelzővel; tárgyszűrő legördülő lista. |
| **Beállítások** (fogaskerék) | `ui/SettingsScreen.kt` | Követés és idősáv, engedélyek, órarend linkről/fájlból, telefon naptárai, kulcsszó-szűrés, helyszínek, mentés, frissítések, súgó. |

Közös komponensek: `ui/Components.kt`; téma és állapotszínek: `ui/theme/Theme.kt`.

## Első lépések

1. **Engedélyek** (az Áttekintés beállítókártyája végigvezet):
   - pontos helymeghatározás, **háttérben is** („Mindig engedélyezés”),
   - értesítések,
   - naptár (csak ha a telefon naptárait használod).

   Ajánlott kikapcsolni az akkumulátor-optimalizálást, különben a rendszer késleltetheti a
   méréseket.
2. **Órarend megadása**: *Beállítások* (iCal-link, `.ics`, telefon naptára), vagy
   *Tárgyak → Új tárgy* a kézi órarendhez.
3. **Követés bekapcsolása.** Innentől az órákat helyméréssel követi. A félév korábbi óráit
   „visszamenőleges” órákként hozza be, ezeket a Naplóban kell jelölni.
4. **Helyszínek ellenőrzése** (*Beállítások → Helyszínek*): a „Nincs beállítva” helyszíneket
   állítsd be, vagy adj meg alapértelmezett helyszínt.
5. **Korlátok**: a *Tárgyak* fülön egy tárgyra koppintva megadható a megengedett hiányzások
   száma és az óratípus.

## Órarend-források

Négy forrás van, vegyesen is használhatók. Mind `CalendarEvent`-eket ad a
[Tracker](app/src/main/java/hu/filctoll/tracking/Tracker.kt) importjának.

| Forrás | Kód | `calendarId` | Megjegyzés |
|---|---|---|---|
| Telefon naptárai | `calendar/CalendarSource.kt` | a rendszer naptár-azonosítója | CalendarContract; az egész napos, lemondott és elutasított eseményeket kihagyja. Nem szinkronizáló, URL-ről feliratkozott naptáraknál „Szinkronizálás bekapcsolása” gombot kínál. |
| iCal-link | `calendar/FeedStore.kt` | `-feedId` | `https://`, `http://`, `webcal://`; 6 óránként frissül, hiba esetén a korábbi tartalom marad. |
| `.ics` fájl | `calendar/FeedStore.kt` | `-feedId` | Egyszeri import, nem frissül. |
| Kézi órarend | `data/ManualStore.kt` | `Long.MIN_VALUE` | Lásd [Kézi tárgyak és órarend](#kézi-tárgyak-és-órarend). |

- Az iCal-értelmező saját (`calendar/IcsParser.kt`): RRULE, EXDATE, időzónák.
- **Neptun** (`calendar/Neptun.kt`): a „Határidő” és „Feladat” eseményeket kihagyja, a címet
  rövidíti: `Tárgy ( - Kurzus) - Oktatók - Tanóra` → `Tárgy (Kurzus)`.
- A **kulcsszó-szűrő** a naptár- és iCal-eseményekre vonatkozik; a kézi órákra nem.
- **Óratípus** (`data/CourseType.kt`): a címből ismeri fel (kulcsszavak, majd a Neptun-kurzuskód:
  `L…` labor, `G…` gyakorlat, `E…` előadás, egyébként a kód végi szám). Kézzel felülírható.

## Kézi tárgyak és órarend

[ManualStore.kt](app/src/main/java/hu/filctoll/data/ManualStore.kt) és
[ManualSubjectsUi.kt](app/src/main/java/hu/filctoll/ui/ManualSubjectsUi.kt).

- `ManualSubject(id, name, slots)`: a tárgy neve egyben a tárgy azonosítója a statisztikában
  (ugyanúgy, mint a naptáras óráknál a cím).
- `TimetableSlot(day, from, to, location, interval, anchorWeek)`: heti óra.
  - `day` 1..7 (hétfő = 1), `from`/`to` percben éjfél óta.
  - `interval`: hetente (1), vagy 2–4 hetente; `anchorWeek` annak a hétnek a hétfője, amelyen
    az óra biztosan van. Egy hét akkor aktív, ha `(hét − anchorWeek) / 7 mod interval == 0`.
  - A szerkesztőben a „Melyik héten van legközelebb?” választóval állítható be, és a
    „Következő alkalmak” előnézet mutatja az eredményt.
- A kézi órák eseményazonosítója stabil FNV-1a hash (`manual:<tárgy>:<óra>`), így a már
  rögzített jelenlétek megmaradnak az órarend szerkesztése után is.
- **Ha egy tárgy nevét módosítod**, az órái, a korlátja, az óratípusa és a ZH-eredményei is
  az új névhez kerülnek. **Törléskor** a tárgy órái törlődnek; a korlát, típus és ZH-k csak akkor,
  ha más forrásból sincs már ilyen nevű óra.
- A kézi tárgyakat a *Tárgyak* fül „saját tárgy” címkével jelöli; koppintásra a szerkesztő nyílik.

## ZH-eredmények

[ExamsScreen.kt](app/src/main/java/hu/filctoll/ui/ExamsScreen.kt).

- `ExamResult(subject, name, score, maxScore, date)`; a pontszám tizedes is lehet (vesszővel
  vagy ponttal írva).
- Tárgyanként csoportosított kártyák: eredmények, százalék, összesítés, folyamatjelző.
- **Tárgyszűrő**: legördülő lista („Minden tárgy” vagy egy tárgy, a ZH-k számával). A szűrés
  közben felvett új ZH tárgya előre ki van töltve.
- Új ZH-nál a név automatikus javaslat („n. ZH”), a tárgy a meglévő tárgyakból választható.

## Hogyan dönti el, hogy ott voltál?

### Szinkronizálás (`Tracker.sync`)

Fut 15 percenként (WorkManager, `SyncWorker`), az app előtérbe kerülésekor, kézi frissítéskor,
valamint újraindítás és appfrissítés után (`BootReceiver`). Lépései:

1. iCal-linkek frissítése (legfeljebb 6 óránként).
2. **Import** (`importEvents`):
   - *Élő órák*: a következő 2 napig, `PENDING` állapottal – ezeket méri.
   - *Visszamenőleges órák*: a félév elejétől a követés kezdetéig, `UNKNOWN` állapottal,
     kézi jelölésre.
   - A forrásból eltűnt, még el nem kezdődött órák (és a jelöletlen visszamenőlegesek) törlődnek.
3. Lejárt órák kiértékelése (`evaluateDue`).
4. Ha a követés be van kapcsolva: mérések ütemezése a következő 8 órára, geofence-ek a
   következő 24 óra helyszíneire (legfeljebb 90 db, min. 100 m sugár).

A **követési idősáv** (`ui/TrackingWindow.kt`, `Settings.inWindow`) bekapcsolásakor csak a
kijelölt napokon és időközben lévő órákat méri.

### Mérés (`Tracker.check`, `CheckWorker`)

`Evaluator.checkpoints`: 20 percnél rövidebb óránál egy mérés középen; hosszabbnál az elején, a
közepén és a végén (`min(10 perc, időtartam/5)` eltolással). Ha az óra már tart és nincs mérés,
azonnal mér egyet. A geofence be- és kilépéseket a `GeofenceReceiver` rögzíti.

### Döntés (`Evaluator.evaluate`, az óra vége után 3 perccel)

Alapszabály: **ha az óra alatt bármikor a helyszínen voltál, jelen voltál.**

| Feltétel | Eredmény |
|---|---|
| Nincs helyszín (alapértelmezett sem) | `UNKNOWN` |
| Megbízható mérés (pontosság ≤ 500 m) a körzetben (`távolság ≤ sugár + min(pontosság, sugár)`) | `PRESENT` |
| Geofence szerint a körzetben voltál | `PRESENT` |
| Megbízható mérések, de egyik sem a körzetben | `ABSENT` |
| Geofence szerint kívül voltál | `ABSENT` |
| Csak pontatlan mérés, vagy semmi adat | `UNKNOWN` |

Hiányzásnál és bizonytalan esetben értesítés kér megerősítést (`Notifications`,
`ConfirmReceiver`); jelenlétnél csak ha be van kapcsolva. Kézzel beállítható még **igazolt
hiányzás** és **elmaradt óra** (ez utóbbi semmilyen statisztikába nem számít). A tényleges
állapot `Session.effective`: a megerősített érték, különben az automatikus döntés.

## Hiányzási statisztika

- **Számolás kezdete**: kézi dátum, vagy automatikusan a félév eleje (ősszel aug. 25.,
  tavasszal febr. 1.; `Settings.semesterStart`).
- **Tárgy = az óra címe** (kézi tárgynál a neve). Az előadás és a gyakorlat külön tárgy.
- `MainViewModel.subjectStats` tárgyanként: jelen, hiányzás, igazolt, ismeretlen, korlát,
  hátralévő órák. A kézi tárgyak órák nélkül is megjelennek.
- `remaining = korlát − hiányzás`; negatív érték = túllépés.
- **Megvan az elegendő jelenlét** (`secured`): van korlát, nincs túllépve, és
  `hátralévő órák ≤ remaining`.
- **Napok nézet** (`ui/WeekdayStats.kt`): a hét napjaihoz rendelt kurzusok; `skippable` = a nap
  korlátos kurzusainak legkisebb maradéka.

## Helyszínek

- A helyszínszövegből normalizált kulcs készül; a koordinátát az Android `Geocoder` adja
  (sikertelenség után 6 óra múlva újrapróbálja).
- **BME-teremkódok** (`location/BmeRooms.kt`): `IB025`, `R507`, `QBF10` stb. épületre képződik
  le; az ismert épületeknél pontos címmel geokódol.
- Forrás: `GEOCODED`, `MANUAL` („Itt vagyok most”), `UNRESOLVED`. Alapértelmezett sugár 150 m.
- **Alapértelmezett helyszín**: a helyszín nélküli vagy koordináta nélküli órákhoz.

## PC-s nézet

[PcViewServer.kt](app/src/main/java/hu/filctoll/sync/PcViewServer.kt),
felülete: `assets/pc/index.html`, panel: `ui/PcViewSheet.kt`.

- Kis HTTP-szerver a telefonon (`8765`-ös port); a gép böngészőjéből nyitható meg ugyanazon a
  Wi-Fi-n. Mutatja az adatokat, és a jelenlét jelölése módosítható.
- Minden új böngészőt egyszer jóvá kell hagyni a telefonon; utána süti azonosítja.
- Csak helyi hálózati címről fogad kérést; a módosító kérésekhez `X-Filctoll` fejléc kell.
- 30 perc tétlenség után magától leáll.

## Mentés és export

[Backup.kt](app/src/main/java/hu/filctoll/data/Backup.kt), *Beállítások → Hiányzások mentése*.

- **JSON** (`filctoll-<dátum>.json`):
  `{"app":"Filctoll","format":1,"sessions":[…],"limits":[…],"manualSubjects":[…],"exams":[…]}`
  - Importáláskor **egyesít, nem töröl**. Meglévő óránál csak a megerősített állapotot veszi
    át; párosítás `eventId+begin`, ennek hiányában `cím+kezdés` alapján.
- **CSV** (`hianyzasok-<dátum>.csv`): pontosvesszős, UTF-8 BOM-mal (a magyar Excelhez).

## Frissítés az appban

[Updater.kt](app/src/main/java/hu/filctoll/update/Updater.kt):

1. lekéri a nyilvános GitHub-repó legutóbbi kiadását (`releases/latest`),
2. összeveti a verziót (`Updater.isNewer`),
3. letölti az APK-t (SHA-256 ellenőrzéssel, ha elérhető),
4. elindítja a rendszer telepítőjét (FileProvider).

Token és bejelentkezés nem kell. Csak https-átirányításokat követ. Előtérbe kerüléskor
12 óránként magától is keres frissítést.

## Kódszerkezet

```
app/src/main/java/hu/filctoll/
├── App.kt, MainActivity.kt   Application (értesítési csatorna, szinkron ütemezése), Compose-belépés
├── calendar/
│   ├── CalendarSource.kt     telefon naptárai
│   ├── FeedStore.kt          iCal-linkek és .ics fájlok
│   ├── IcsParser.kt          iCal-értelmező
│   └── Neptun.kt             Neptun-címek tisztítása
├── data/
│   ├── Entities.kt, Dao.kt   Room-entitások és DAO-k
│   ├── AppDatabase.kt        Room-adatbázis (filctoll.db, version 1)
│   ├── Prefs.kt              beállítások, kézi óratípusok, belső állapot
│   ├── ManualStore.kt        kézi tárgyak, órarend, ZH-eredmények
│   ├── CourseType.kt         óratípus-felismerés
│   └── Backup.kt             JSON-mentés/-import, CSV-export
├── location/                 helymérés, geokódolás, BME-termek, geofence
├── tracking/
│   ├── Tracker.kt            szinkron, import, ütemezés, mérés, kiértékelés
│   ├── Evaluator.kt          döntési szabály, mérési időpontok (tiszta logika)
│   ├── Workers.kt            SyncWorker, CheckWorker, Scheduler
│   ├── Receivers.kt          értesítésgombok, BootReceiver
│   └── Notifications.kt      megerősítő értesítések
├── sync/PcViewServer.kt      PC-s nézet HTTP-szervere
├── ui/
│   ├── AppRoot.kt            alsó navigáció, felső sáv, Beállítások megnyitása
│   ├── MainViewModel.kt      állapot és műveletek, subjectStats()
│   ├── HomeScreen.kt, CalendarScreen.kt, HistoryScreen.kt, SubjectsScreen.kt,
│   │   ExamsScreen.kt, SettingsScreen.kt
│   ├── ManualSubjectsUi.kt   tárgyszerkesztő, óra-párbeszéd, heti órarend
│   ├── WeekdayStats.kt       Napok nézet számolása
│   ├── TrackingWindow.kt     követési idősáv beállítása
│   ├── PcViewSheet.kt        PC-s nézet panel
│   ├── Components.kt, PermissionsPanel.kt
│   └── theme/Theme.kt
├── update/Updater.kt         frissítés GitHub Releases-ről
└── util/                     formázás, engedélyek, aszinkron segédek
```

Ikon: `res/drawable/ic_launcher_foreground.xml` (pipa és filctoll sötét háttéren, neonzöld
heggyel), `ic_launcher_monochrome.xml` (témázott ikon), `ic_stat_notify.xml` (értesítés);
háttérszín: `values/colors.xml`.

## Adattárolás

**Room** (`Entities.kt`):

| Tábla | Lényeg |
|---|---|
| `sessions` | Egy óra egy előfordulása (egyedi: `eventId + begin`); automatikus döntés, megjegyzés, kézi megerősítés. |
| `samples` | Helymérés egy óra alatt: idő, távolság, pontosság. |
| `places` | Helyszín: kulcs, koordináta, cím, sugár, forrás. |
| `place_events` | Geofence be-/kilépés, 30 napig. |
| `subject_limits` | Megengedett hiányzás tárgycím szerint. |

**SharedPreferences**: `settings` (követés, idősáv, naptárak, kulcsszavak, …), `course_types`
(kézi óratípusok), `feeds` (iCal-források), `manual` (kézi tárgyak és ZH-k, JSON-ban).

## Fejlesztés

Kotlin, Jetpack Compose (Material 3), Room (KSP), WorkManager, Play Services Location.
JDK 17 és Android SDK 36 kell.

```powershell
.\gradlew.bat assembleDebug
.\gradlew.bat testDebugUnitTest
.\gradlew.bat lintDebug
.\gradlew.bat assembleRelease
```

A kész APK helye: `app/build/outputs/apk/<debug|release>/`.

**Egységtesztek** (`app/src/test/`, JUnit 4, Android nélkül): `EvaluatorTest`, `IcsParserTest`,
`NeptunTest`, `SemesterTest`, `BackupCsvTest`, `CourseTypeTest`, `WeekdayStatsTest`,
`TrackingWindowTest`, `ManualStoreTest` (heti és többhetes ismétlődés, óraátállítás,
pontszámok). Az `org.json` a JVM-tesztekben nem elérhető, ezért a JSON-kód ott nem tesztelhető.
