# Helyi szinkron – 2.1.0, protokoll 1

## Hatókör

Kézzel indított, páronkénti, kizárólag előtérben futó adatcsere. IPv4-es közös Wi-Fi vagy hotspot szükséges; az app nem konfigurálja a hotspotot, nem végez automatikus hálózatfelderítést, nem használ DNS-t vagy internetes szolgáltatást. A felhasználó választ a helyi, privát/link-local interfészcímekből. Loopback kizárólag tesztkonstruktor-paraméterrel engedélyezett, a felületről nem.

Minden engedélyezett peer teljes közös adatot kap, nem szerepkör szerint szűrt részhalmazt. A csoportos találkozó két környi páros adatcserét igényel a választott központi telefonnal, közben szerkesztés nélkül. Az app nem állítja, hogy élő csoportos konvergenciát nyújt.

## Változatkövetés

Az SQLite meglévő titkosított `entities` táblájában `syncstate` rekordok tárolják a tagonkénti, ügyenkénti és közösbeállítás-csoportonkénti többértékű regisztereket. Minden verzió vektorórát és teljes JSON-tartalmat (törlésnél nullt) tartalmaz. A készülék íróazonosítója külön, titkosított helyi rekordban van, nem utazik mentéssel vagy szinkronnal. Visszaállításkor új azonosító keletkezik. A lokális adat és a hozzá tartozó változat egy tranzakcióban mentődik.

A régi, változatkövetés nélküli adatok kanonikus JSON-tartalmának SHA-256 értéke közös determinisztikus bázist ad. Eltérő régi másolatok ugyanazzal az entitásazonosítóval nem tekinthetők bizonyítottan egymás leszármazottjának: ütközést okoznak. A közös beállítások gyökere tartalmazza a gyári alapértékek bázisát is, így az üres új telefon alapbeállítása nem verseng egy meglévő szervezet beállításával.

Összefésüléskor az okságilag megelőzött verziók elhagyhatók; a párhuzamos verziók megmaradnak. Azonos tartalmú párhuzamos verziók órái egyesülnek. Az óraegyezés eltérő tartalommal hibát jelent. Időbélyeg alapján nincs győztesválasztás. A felület egy stabil, hash szerinti élő változatot vetít ki, de a többit, mellékleteiket és a törlési alternatívát megőrzi, és döntést kér. Normál szerkesztés nem oldhat fel észrevétlenül egy ütközést. A választás valamennyi ismert konfliktusóra fölé ír új verziót.

Törléskor a nulltartalmú verzió megmarad, nem történik automatikus tombstone-GC. Így egy régen offline telefon régi példánya nem támasztja fel a törölt adatot. A törlés és a párhuzamos új szerkesztés viszont szándékosan kézi döntést kér. A változatkövetés nem véd rosszindulatú, már jóváhagyott peer által kitalált oksági órák ellen; a párosított résztvevők megbízhatónak tekintendők.

## Kapcsolatok és mellékletek

Az ügyben tárolt történeti taghivatkozás törölt tag esetén nem hoz létre személyt. A kivetített ügyben nincs érvénytelen felelős, és a felület ellenőrzési figyelmeztetést ad; az eredeti verzióhivatkozás a változatban megmarad, amíg az ügyet újra el nem mentik. A kategóriatörléssel párhuzamosan létrejött ügy rejtett helyettesítő kategóriát kap, amelyet a Beállításokban lehet rendezni. A feloldott hiányok normál mentéssel kerülnek be a változatkövetésbe.

Minden élő és ütköző ügyváltozat fényképei és dokumentumai a csomag részei. A melléklet azonosítója változatlan tartalmat jelöl; azonos azonosító és eltérő SHA-256 esetén a teljes import elutasított. Az összefésülés előtt a ZIP összes bejegyzését, méretét, ellenőrzőösszegét és hivatkozását ellenőrizzük. Nincs fájlkibontás tetszőleges útvonalra. Módosítás csak ezután, egy SQLite-tranzakcióban történik. Takarításkor az ütköző változatok hivatkozásai is számítanak.

A telefon saját témája, saját tagprofil-választása és értesítési beállításai nem szerepelnek a hálózati jegyzékben. A készülékzár külön helyi preferencia. A rövid globális tevékenységnapló helyi, nem szinkronizált; az ügyenkénti idővonal a teljes ügyverzió része.

## Kapcsolat és titkosítás

Az egyszer használható QR-kód privát IPv4-címet, portot és 256 véletlen bit titkot tartalmaz. A listener csak egy explicit indítástól él, egy kapcsolathoz használható, legfeljebb tíz percig. Kilépés vagy Activity.onStop lezárja a socketeket. Nyitott kapcsolat mellett a képernyő bekapcsolva marad. A release felület és a QR-olvasó FLAG_SECURE védelmet használ.

A kézfogás új, 32 bájtos szerver- és kliensnonce-ot használ. A QR-titokkal címkézett HMAC-SHA256 bizonyíték hitelesíti mindkét felet és mindkét nonce-ot. A kapcsolatkulcs, iránykulcsok, jóváhagyás, commit-nyugta és kijelzett ellenőrzőkód elkülönített címkével származnak. A hatjegyű kód kizárólag emberi ellenőrzésre való, nem a titkosítás kulcsa. A két irány eltérő kulcsot kap. A friss nonce-ok miatt korábbi kapcsolat bizonyítékai és csomagjai nem játszhatók vissza új munkamenetben.

A csomagokhoz a már használt BackupCrypto blokkos AES-256-GCM formátumot alkalmazzuk, véletlen sóval, 210 000 körös PBKDF2-HMAC-SHA256-tal és blokkonként 64 KiB-os felső határral. A jelszó itt nem emberi jelszó, hanem az iránykulcs hexadecimális reprezentációja. A fejléc, blokksorszám és blokkhossz hitelesített; kötelező a záróblokk, utólagos bájtokat nem fogadunk el. A bejövő fájl teljes hitelesítése megelőzi a ZIP ellenőrzését és az importot. A teljes megvalósítás egyedi alkalmazásprotokoll; nem külső biztonsági audit eredménye.

Az átmeneti olvasható ZIP az app privát gyorsítótárába kerül, és végül törlődik. Indításkor a megszakadt művelet maradványai is törlődnek. A tokenek nem kerülnek naplóba, mentésbe vagy külső tárhelyre. A TCP hosszelőtag korlátozott; a tartalom hitelesítéséről az AEAD gondoskodik. Kapcsolódásra 10 másodperc, socketműveletre/jóváhagyásra 60 másodperc a várakozási határ.

## Megszakadás és nyugta

1. A jóváhagyott kliens elküldi a saját teljes változatjegyzékét és mellékleteit.
2. Az indító ellenőriz, tranzakcióban összefésül, és visszaküldi az összefésült állapotot.
3. A kliens ellenőriz és tranzakcióban összefésül, majd hitelesített commit-nyugtát küld.

Nincs elosztott, kéttelefonos atomikus tranzakció. Megszakadáskor az egyik oldalon már végleges lehet az import. Az új párosítással ismételt művelet oksági és azonosító-alapú, így nem hoz létre duplikátumokat. A felület csak a sikeresen végrehajtott helyi import/ellenoldali nyugta után jelez sikert.

A leállítás először lezárja a hálózatot, és megvárja a már elkezdett helyi művelet befejeződését. A Vissza gomb csak ezután enged másik adatképernyőre, így folyamatban lévő import mellett nem lehet egy korábbi állapotot szerkeszteni. A munkamenet állapotváltása és lezárása szinkronizált; az indulás előtt megszakított feladat sem hagyhat beragadt foglaltságjelzést.

A helyi adatbázis LocalCipher rétege a meglévő IV + AES-GCM tartalom formátumot megőrizve, 16 KiB-os update hívásokkal dolgozik. Ez elkerüli az Android Keystore egyes szolgáltatóinak nagy egyszeri bemenetre vonatkozó korlátját. A visszafejtett tartalmat csak sikeres végső hitelesítés után adja át a hívónak. A korábbi titkosított adatok formátuma változatlanul olvasható.

## Mentés és határok

A .cof formátum 3-as sémája a teljes változatjegyzéket és a konfliktusmellékleteket is menti; 1-es/2-es séma beolvasható. Régi app a 3-as sémát elutasítja. A teljes visszaállítás továbbra sem szinkron: szándékosan lecseréli a helyi nyilvántartást.

Egy teljes adatcsomag 500 MiB, a jegyzék 20 MiB. Legfeljebb 10 000 kivetített ügy és 10 000 tag, összesen 100 000 entitás/törlési jelölés, 180 000 melléklet, entitásonként 16 párhuzamos verzió és 256 óraelem fogadható. A limit túllépése hiba, nem csonkolás. Nincs blokk-delta, tömörítésen túli forgalomoptimalizálás vagy központi szerver. A forrásban lévő tesztek a merge-, archívum-, titkosítási, socket-, tárolási és felületi hibautakat külön vizsgálják.
