# Glass Widgets

Pět widgetů pro Android ve stylu „mléčné sklo + tečková matice“. Náhrada za sestavu
z KWGT, u které na HyperOS mizely ikony.

| Widget | Obsah |
| --- | --- |
| Hodiny | čas, datum, počasí |
| Info | operátor, baterie, profil a dvě tlačítka |
| Dock | čtyři tlačítka aplikací a hledání (výchozí prohlížeč) |
| Nákupní seznam | košík s počtem, mikrofon, přidání a posuvný seznam k odškrtávání |
| Přehrávač hudby | obal z teček na desce, průběh skladby, hlasitost, výstup zvuku a ovládání toho, co hraje |

Hotové APK je v [`dist/GlassWidgets.apk`](dist/GlassWidgets.apk) (Android 12 a novější).

## Proč tu ikony nemizí

- **Ikony a font** jsou součástí APK. Není odkud je „nenačíst“.
- **Hodiny** se překreslují každou minutu přesným alarmem, který aplikaci v případě
  potřeby znovu spustí. Launcher neumí do samoběžného `TextClock` načíst cizí font, takže
  tečkové číslice musí kreslit aplikace. Pro jistotu je v nastavení přepínač
  *Systémové číslice*: ty kreslí přímo launcher a běží, i když systém aplikaci zabije.
- **Počasí, baterie, operátor** obnovuje úloha jednou za 15 minut. Když ji systém zdrží,
  zůstane poslední hodnota; nic nezmizí.

## Jak funguje sklo

Widget nevidí, co launcher kreslí pod ním, a Android 14+ už aplikacím tapetu nevydá.
Aplikace proto potřebuje vlastní kopii obrazu tapety:

- **Živá tapeta, kterou aplikace zná** (Astro tapeta): její plocha je nehybný obraz
  s pohyblivým světlem navrch. Aplikace si ten obraz vezme přímo ze souborů tapety, bez
  jakéhokoli nastavování, a hlídá si, jestli je tapeta pořád nastavená.
- **Jiná tapeta**: v aplikaci vybereš obrázek tapety nebo screenshot prázdné plochy.
- **Bez obrazu** je sklo čiré (průsvitné, se světelnou hranou).

Obraz se rozmaže a každá dlaždice si z něj vezme přesně ten kus, nad kterým leží. Sklo není
úplně neprůhledné, takže pohyb živé tapety pod ním lehce prosvítá (posuvník *Průhlednost
skla*). Navrch přijde tón, světlo zleva shora, jemné zrno a světelná hrana.

Polohu na obrazovce se widget dozví z klepnutí: Android předává příjemci kliknutí
souřadnice dotčeného prvku. Proto se po přidání na widget **jednou klepne** („TAP TO ALIGN
GLASS“). Po přesunutí stačí klepnout na kteroukoli dlaždici (u nákupního seznamu na košík,
mikrofon nebo plus, u přehrávače na kterékoli tlačítko), po změně velikosti se zarovnání vyžádá znovu.

## Odezva na dotek

Po zarovnání je každá dlaždice a každé tlačítko samostatný prvek. Dotek zvýrazní jen ten
jeden: rozsvítí se v jeho vlastním tvaru (bílé tlačítko ztmavne) a po puštění zhasne.
Rám widgetu sám na dotek nereaguje.

Nic se při tom nehýbe ani nezmenšuje, a to záměrně: launcher HyperOS přehrával animaci
zmenšení od nuly při každém překreslení widgetu (i při změně minuty), takže dlaždice
problikávaly.

## Nákupní seznam

- **Klepnutí na řádek** položku odškrtne přímo na ploše, nic se neotevírá. Odškrtnutá zůstane
  chvíli na místě a pak se přesune dolů pod *BOUGHT*; další klepnutí ji vrátí. *CLEAR* smaže
  koupené.
- **Plus** otevře nad plochou skleněný panel s polem a návrhy toho, co kupuješ nejčastěji.
  Množství se píše rovnou za název (`jogurt 4 ks`, `2 litry mléka`), víc položek oddělí čárka.
- **Mikrofon** diktuje; jazyk se řídí zemí SIM karty, ne jazykem telefonu. Rozpoznaný text se
  nejdřív ukáže v poli.
- **Košík** otevře celý seznam: úprava, přesouvání za úchyt, mazání.
- **Prázdný seznam** nabídne obvyklé položky k přidání jedním klepnutím.

Seznam je uložený jen v aplikaci v telefonu (a v jeho záloze, je-li zapnutá). Řádky se posílají
do launcheru rovnou s widgetem, ne až na vyžádání, takže nezůstanou prázdné, když systém
aplikaci uklidí. Samotné odškrtnutí ale aplikaci na okamžik potřebuje: na HyperOS proto musí
mít povolené automatické spouštění.

## Přehrávač hudby

Sám nic nepřehrává. Ukazuje a ovládá to, co v telefonu právě hraje, ať je to Apple Music
nebo jiný přehrávač.

- **Deska** ukazuje obal alba z teček, 60 teček kolem ní průběh skladby. Klepnutí na desku
  nebo název otevře nad plochou skleněný panel s barevným obalem a posuvníky skladby
  a hlasitosti.
- **Tlačítka** fungují rovnou na ploše: přehrát/pozastavit, předchozí a další skladba,
  hlasitost po jedné z devíti teček. U podcastů se místo skladeb skáče o 15 s zpět a 30 s dál.
- **Výstup** nabídne, kam má zvuk hrát (od Androidu 14 systémový výběr, jinak nastavení
  Bluetooth), tlačítko vlevo nahoře otevře přehrávač.
- **Když nic nehraje**, zůstane na desce ztlumeně poslední skladba. *Přehrát* se ji pokusí
  spustit znovu; když se do pěti vteřin nic neozve, otevře přehrávač.

Android dovolí číst přehrávání jen aplikacím s **přístupem k oznámením**, aplikace nastavením
provede. O oznámení samotná si neříká: všechny jejich druhy má v manifestu vypnuté. Název
a obal poslední skladby zůstávají v telefonu, mimo zálohu.

Některé přehrávače, podle všeho i Apple Music, neposlouchají přímé příkazy cizích aplikací, jen
klávesy jako ze sluchátek. Widget proto zkusí další cestu, když přehrávač na první nezareaguje,
a tu funkční si zapamatuje.

## Co se otevře po klepnutí

Každou dlaždici jde v aplikaci nasměrovat na libovolnou aplikaci nebo vestavěnou akci.
Výchozí stav: hodiny → budíky, datum → kalendář, počasí → aplikace Počasí (a obnovení dat),
síť a baterie → příslušné nastavení, profil → nastavení telefonu, hledání → **výchozí
prohlížeč telefonu**, mikrofon → hlasové hledání, pravé tlačítko → Google Lens. Tlačítkům
ve vyhledávacím řádku jde změnit i ikona. U přehrávače se volí aplikace, která se otevře,
když nic nehraje (výchozí je Apple Music).

## Co se bere z telefonu

- **Poloha pro počasí**: přibližná poloha telefonu, zaokrouhlená asi na kilometr; posílá se
  jen službě Open-Meteo. S povolením „vždy“ se obnovuje i na pozadí, jinak při otevření
  aplikace a při klepnutí na widget. Ruční výběr města zůstává jako druhá možnost.
- **Jednotky teploty a zápis data**: podle země, kde se telefon používá (SIM karta, pak síť,
  až nakonec jazyk telefonu) – anglicky nastavený telefon v Česku tak ukazuje °C a 18.12.
  Obojí jde v aplikaci nastavit ručně.
- **12/24 h a jazyk dne v týdnu**: podle nastavení telefonu.
- **Operátor a baterie**: ze systému.
- **Co hraje**: skladba, interpret, obal, čas a výstup zvuku; nic z toho telefon neopouští.
- **Tapeta pro sklo**: viz výše.

## Nastavení

1. Nainstaluj APK a otevři **Glass Widgets**; povol přibližnou polohu, chceš-li počasí bez
   vybírání města.
2. *Sklo a tapeta*: u známé živé tapety není co dělat, jinak vyber obrázek tapety nebo
   screenshot prázdné plochy.
3. Vyplň jméno a fotku; u tlačítek zvol aplikace a ikony.
4. *Přidat na plochu* → přidej widgety a na každý jednou klepni.
5. Chceš-li přehrávač, propoj ho v části *Přehrávač hudby*.
6. Na HyperOS povol aplikaci automatické spouštění a vypni pro ni omezení baterie
   (tlačítka jsou v aplikaci dole), ať hodiny, počasí a baterie běží včas.

## Sestavení

```
./gradlew testDebugUnitTest   # testy rozložení + vykreslení widgetů do app/build/shots
./gradlew assembleRelease     # app/build/outputs/apk/release/app-release.apk
```

Potřebuje Android SDK (platform 36) a JDK 17+. `signing/glass.keystore` je sdílený klíč
jen k tomu, aby šly nové verze instalovat přes staré; nic jiného nechrání.

- `tools/make_font.py` generuje font GlassDot (5×7 tečková matice) do `res/font`.
- `tools/make_icons.py` převádí ikony Phosphor na vektorové drawable.
- `tools/make_rings.py` generuje tečky průběhu a hlasitosti přehrávače.

## Licence třetích stran

Ikony [Phosphor](https://phosphoricons.com) (MIT, viz `licenses/`), tvary znaků z
[oled-font-5x7](https://www.npmjs.com/package/oled-font-5x7) (MIT), počasí
[Open-Meteo](https://open-meteo.com).
