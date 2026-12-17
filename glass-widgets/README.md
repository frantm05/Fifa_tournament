# Glass Widgets

Tři widgety pro Android ve stylu „mléčné sklo + tečková matice“. Náhrada za sestavu
z KWGT, u které na HyperOS mizely ikony.

| Widget | Obsah |
| --- | --- |
| Hodiny | čas, datum, počasí |
| Info | operátor, baterie, profil a dvě tlačítka |
| Dock | čtyři tlačítka aplikací a hledání Google |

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
Proto si v aplikaci vybereš obrázek tapety (nejpřesnější je screenshot prázdné plochy).
Aplikace si ho uloží, rozmaže a každá dlaždice si z něj vezme přesně ten kus, nad kterým
leží. Přidá tón, odlesk, jemné zrno a světelnou hranu.

Polohu na obrazovce se widget dozví z klepnutí: Android předává příjemci kliknutí
souřadnice dotčeného prvku. Proto se po přidání na widget **jednou klepne** („TAP TO ALIGN
GLASS“). Po přesunutí stačí klepnout na kteroukoli dlaždici, po změně velikosti se
zarovnání vyžádá znovu.

## Nastavení

1. Nainstaluj APK a otevři **Glass Widgets**.
2. *Sklo a tapeta* → vyber obrázek tapety nebo screenshot prázdné plochy.
3. Vyplň jméno, fotku a město pro počasí; u tlačítek zvol aplikace a ikony.
4. *Přidat na plochu* → přidej widgety a na každý jednou klepni.
5. Na HyperOS povol aplikaci automatické spouštění a vypni pro ni omezení baterie
   (tlačítka jsou v aplikaci dole), ať hodiny, počasí a baterie běží včas.

## Sestavení

```
./gradlew testDebugUnitTest   # testy rozložení + vykreslení widgetů do app/build/shots
./gradlew assembleRelease     # app/build/outputs/apk/release/app-release.apk
```

Potřebuje Android SDK (platform 36) a JDK 17+. `signing/glass.keystore` je sdílený klíč
jen k tomu, aby šly nové verze instalovat přes staré; nic jiného nechrání.

- `tools/make_font.py` generuje font GlassDot (5×7 tečková matice) do `res/font`.
- `tools/make_icons.py` převádí ikony Remix Icon na vektorové drawable.

## Licence třetích stran

Ikony [Remix Icon](https://remixicon.com) (viz `licenses/`), tvary znaků z
[oled-font-5x7](https://www.npmjs.com/package/oled-font-5x7) (MIT), počasí
[Open-Meteo](https://open-meteo.com).
