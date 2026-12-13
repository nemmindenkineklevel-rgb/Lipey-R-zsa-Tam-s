# Szervezeti Ügykezelő 2.1.0

Magyar nyelvű, natív Kotlin / Jetpack Compose Android-alkalmazás. Offline működik, nem igényel felhőt, felhasználói fiókot vagy előfizetést. A 2.1.0 helyi, kézzel indított kétirányú szinkronizálást ad hozzá közös Wi-Fi-n vagy hotspoton. Az Android INTERNET engedélye a helyi TCP-kapcsolathoz szükséges; nincs internetes végpont, DNS-alapú párosítás, telemetria vagy háttérszinkron.

A 2.0.3-as kiadás új alkalmazásneve Szervezeti Ügykezelő. Az ikonfelirat, a feloldási képernyő, a rendszer feloldási ablaka és az alkalmazás névjegye ezt használja. A beállításokban megadott szervezetnév továbbra is az ügyek és PDF-ek saját fejléce; a meglévő beállításokat a névcsere nem írja át.

## Funkciók

- QR-párosítás, mindkét fél által jóváhagyott, titkosított helyi adatcsere. Tagok, elérhetőségek, ügyek/programok, felelősök, ügyelőzmények, fotók, dokumentumok és közös beállítások összefésülése.
- Oksági változatkövetés, továbbadott törlési jelölések; párhuzamos módosításoknál megőrzött változatok és kézi döntés. A telefon saját témája, profilválasztása, értesítései és készülékzára nem szinkronizálódnak.
- Ügyek, beszámolók és programok; határidő, státusz, prioritás, felelősök és hat fénykép.
- Keresés és szűrés, tagnyilvántartás, tevékenységnapló, nyilvános megosztás és CSV.
- Testreszabás: szervezetnév, listafeliratok és sorrend, saját/rejtett kategóriák és feladatkörök, lezártságot jelző státuszok.
- Kategóriák törlése: használt kategóriánál kötelező célkategóriát választani; az ügyek és mellékleteik megmaradnak. A törlés és az átsorolás a Beállítások mentése gombbal, egy tranzakcióban történik.
- Napi teendők, saját tagprofil szerinti helyi szűrés, határidős helyi értesítések.
- Ügyenkénti idővonal, belső/nyilvános fejlemények; gyorsrögzítés, kameragomb és egyszeri GPS-helyadat.
- Titkosított dokumentumcsatolmányok; lapozható PDF-előnézet, mentés és Android-megosztás.
- Kijelölt ügyekből PDF-beszámoló: egymástól függetlenül választható belső leírás/előzmények, felelősök/elérhetőségek és fotók.
- Világos/sötét/rendszerhez igazodó megjelenés; 500 MiB-os titkosított mentés.

## Telepítés és frissítés

A nyilvános forráskiadás nem tartalmazza az eredeti alkalmazás aláírókulcsát. A debug APK vagy más kulccsal aláírt APK nem telepíthető az eredetileg aláírt alkalmazás frissítéseként. Meglévő adatok esetén először készíts biztonsági mentést.

## Találkozós szinkronizálás

Adatok → Helyi szinkronizálás. A telefonok közös Wi-Fi-n vagy az egyik telefon hotspotján legyenek. A teljes személyes és belső adatcseréhez mindkét oldalon jóváhagyás kell. Az indító QR-kódot mutat, a másik beolvassa és megnyomja a Szinkronizálás gombot; az indító az azonos ellenőrzőkód láttán engedélyez. Egy kód egyszer használható, legfeljebb tíz percig. Háttérbe lépés, lezárás vagy kilépés leállítja a kapcsolatot. Megszakítás után új párosítással biztonságosan ismételhető.

Három vagy több telefonhoz válasszatok egy központi telefont. Az első körben mindenki vele szinkronizál, az ütközéseket rendezitek, majd a második körben a többiek újra csatlakoznak hozzá. Ez nem automatikus csoportos vagy valós idejű szinkron.

Az ügyenkénti előzmények közösek; az áttekintés rövid, készülékhelyi tevékenységnaplója nem kerül át. Ugyanaz a kézzel, külön felvett személy két külön azonosítóval két tag marad: nincs bizonytalan név/telefonszám alapú automatikus összevonás. Első összekötés előtt mindkét telefonról készítsetek mentést.

Protokoll és korlátok: docs/Helyi_szinkron_technikai_leiras.md.

## Megnyitás és fordítás

1. A letöltött vagy klónozott tároló gyökérmappáját nyisd meg Android Studióban.
2. JDK 17, Android SDK Platform 35, Build Tools 34.0.0 szükséges.
3. Az első Gradle-szinkronizálás internetet igényel a függőségekhez; a kész app nem.
4. `./gradlew assembleDebug testDebugUnitTest lintDebug` (Windows: gradlew.bat).
5. APK: app/build/outputs/apk/debug/app-debug.apk.
6. Eszközös tesztek: `./gradlew connectedDebugAndroidTest`.

Wrapper: Gradle 8.9, AGP 8.7.3, Kotlin 2.0.21, Compose BOM 2024.12.01. Minimum Android 8.0 / API 26; compile/target SDK 35. A release build R8-optimalizált; a nyilvános forrásból alapértelmezetten aláíratlan release készül. A gépfüggő local.properties és a build-gyorsítótárak nincsenek a csomagban.

## Aláírás

Az eredeti aláírókulcsot és hitelesítő adatokat szándékosan kihagytuk. A release build aláírása külön, privát kiadási folyamatban történik.

## Felépítés és adatvédelem

- domain/: modellek, stabil azonosítós menük, validáció, szűrés, nyilvános adatprojekció és CSV-védelem.
- data/: SQLite v2, titkosított rekordok/fotók, 256 KiB-os titkosított dokumentumblokkok, import és tranzakciós mentés/visszaállítás.
- security/: Android Keystore, AES-256-GCM és hordozható jelszavas mentés.
- sync/: oksági többváltozatos regiszter, archívumellenőrzés, QR-párosítás, hitelesített helyi kapcsolat és kizárólag előtérben élő munkamenet.
- export/: natív többoldalas PDF, hálózati konverter és letöltendő betűkészlet nélkül.
- notifications/: helyi, nem pontos időzítésű AlarmManager-emlékeztetők.
- ui/: magyar Compose-felület, ViewModel, PDF-előnézet és Android-intentek.
- src/test/: domain-, titkosítási, migrációs, adatbázis- és Compose-tesztek.
- src/androidTest/: Keystore, natív PDF-készítés/renderelés és érintéses munkafolyamatok. A használt Robolectric nem valósítja meg a PdfDocument natív motorját, ezért a PDF tesztje Androidon fut.

A helyi tartalom AES-256-GCM titkosított; a készülékkulcsot az Android Keystore kezeli. A release app képernyőfotó-tiltással és kérhető képernyőzárral működik. Az Android automatikus felhőmentése és adatköltöztetése letiltott. Névjegyzék-olvasási engedély nincs. INTERNET a helyi adatcseréhez, CAMERA a QR-olvasáshoz és fotózáshoz szükséges. A saját tagprofil szűrő, nem jogosultságvédelem; a párosított fél a teljes közös adatállományt megkapja.

A .cof mentés PBKDF2-HMAC-SHA256 (210 000 iteráció, véletlen só) és AES-256-GCM alapú, 64 KiB-os hitelesített blokkokkal, fejléccel és záróblokkal. Belső ZIP: data.json, photos/, documents/. Az új, 3-as séma a változatkövetést, törlési jelöléseket, ütköző változatokat és azok mellékleteit is menti. Az 1-es és 2-es séma továbbra is beolvasható; a 2.1.0 mentése régebbi appba nem tölthető vissza. Visszaállításkor új helyi íróazonosító keletkezik, nem klónozódik a másik telefon azonossága.

Visszaállítás előtt teljes hitelesítés, séma-, kapcsolat-, elemszám-, név- és méretellenőrzés történik, majd egy SQLite-tranzakció cseréli le az adatokat. Ez nem összefésülés. Hibás jelszó vagy sérült mentés nem cseréli le a meglévő adatokat. Az elveszett jelszó nem állítható helyre.

Az átmeneti olvasható ZIP az app privát gyorsítótárába kerül, majd törlődik; megszakadás után következő indításkor takarítás történik. A megosztott fotók, PDF-ek és dokumentumok másolatai a következő, 24 órán túli indításkor törlődnek. A FileProvider ideiglenes olvasási hozzáférést ad. A fogadó fél a megosztott fájlt megőrizheti.

A nyilvános export kihagyja a belső leírást, belső előzményeket és taghozzárendelések adatait; az ismert neveket és elérhetőségeket is kitakarja. Ez nem általános anonimizáló: a szabad szöveget és képeket megosztás előtt ellenőrizni kell. A PDF-ben a belső leírás/előzmények és a felelősök/elérhetőségek külön kapcsolhatók. A felelősök adatai alapból kimaradnak, belső leírás választásakor is. Kikapcsolt felelősexportnál az ismert tagneveket és elérhetőségeket a szöveges részekből is kitakarjuk; a képeket külön kell ellenőrizni. A belső adatokat vagy felelősöket tartalmazó PDF és az eredeti csatolmány nem titkosított export, külön jóváhagyást kér. A CSV képletbefecskendezés elleni védelemmel, UTF-8 BOM-mal, pontosvesszővel készül.

## Korlátok

- Nincs internetes/háttérszinkronizálás, felhős szerver, fiók, jogosultsági szerepkör vagy automatikus mentés. A helyi átvitel nem helyettesíti a mentést, mert a törlés is továbbadódik.
- A helyi kapcsolat IPv4-et igényel. Vendéghálózati eszközelkülönítés, VPN vagy gyártói hotspot-korlát blokkolhatja; ilyenkor saját, megbízható hotspotot próbáljatok. Két fizikai telefon Wi-Fi/hotspot és optikai QR-próbája a helyszíni átvételi teszt része.
- Teljes szinkroncsomag kerül átvitelre, nem csak a különbség. Csomagonként 500 MiB, 20 MiB adatjegyzék, összesen 100 000 élő/törölt entitás, entitásonként 16 ütköző változat és 256 író/bázis-óraelem a határ. A törlési jelöléseket nem takarítjuk el automatikusan, így régen nem látott telefon sem támaszthat fel csendben törölt adatot.
- Az értesítés akkukímélés miatt késhet; kényszerített leállítás után újranyitás szükséges. Android 13-tól engedély kell.
- Hat kép/bejegyzés; importkor maximum 30 MB/kép; legfeljebb 1920 pixel, JPEG 85%, EXIF nélkül.
- Tizenkét dokumentum/bejegyzés, 20 MiB/fájl. PDF, DOC/DOCX, ODT, TXT, CSV, XLS/XLSX. Más formátum megnyitásához külső app kellhet.
- Egy PDF: legfeljebb 50 bejegyzés, képekkel legfeljebb 30 fotó.
- Egy mentés: legfeljebb 10 000 ügy, 10 000 tag, 20 MiB adatjegyzék; 500 MiB ZIP és összes kibontott tartalom. A titkosítási fejlécek a végleges fájlhoz kis többletet adnak. Célszerű 1–2 GB szabad hely.
- A piszkozat túléli a forgatást, a folyamat leállítását nem.
- Megosztás a telepített fogadóappoktól függ; a térkép külön alkalmazás.
- Rootolt, feltört vagy feloldva átadott készülék minden támadása ellen nincs védelem.

## Hivatalos technikai források

- https://developer.android.com/reference/android/graphics/pdf/PdfDocument
- https://developer.android.com/develop/background-work/services/alarms
- https://developer.android.com/develop/ui/views/notifications/notification-permission
- https://developer.android.com/training/data-storage/shared/documents-files
- https://developer.android.com/privacy-and-security/keystore
- https://developer.android.com/privacy-and-security/local-network-permission
- https://github.com/journeyapps/zxing-android-embedded
- https://github.com/zxing/zxing

A szinkronizálás kiadási ellenőrzései: docs/Tesztelesi_eredmenyek_2.1.0.txt. A jelentés a 2026. október 23-i eredeti kiadásról szól, nem a mostani nyilvános forráskiadás friss tesztjeiről. A GitHub Actions eredményei az adott commit ellenőrzését dokumentálják.


## Képernyőképek

A 2026. október 23-i 2.1.0 kiadás eredeti emulátorfelvételei, élő ügyadatok nélkül.

| Világos téma | Sötét téma |
| --- | --- |
| ![Helyi szinkronizálás, világos téma](docs/screenshots/sync-light.png) | ![Helyi szinkronizálás, sötét téma](docs/screenshots/sync-dark.png) |

## Licenc és közreműködés

A projekt saját forráskódja és dokumentációja [MIT licenc](LICENSE) alatt érhető el. A külső függőségek és a Gradle wrapper saját licencük alatt maradnak. [Közreműködés](CONTRIBUTING.md) · [Biztonság](SECURITY.md) · [Kiadások](https://github.com/nemmindenkineklevel-rgb/Lipey-R-zsa-Tam-s/releases).
