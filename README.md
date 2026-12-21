# Installera Fullmoon IPTV på din TV

Funkar på Google TV och Android TV (Philips, Sony, TCL, Chromecast med Google TV m.fl.). Ingen dator behövs.

1. Öppna **Play Butik** på TV:n, sök efter **Downloader** (av AFTVnews) och installera.
2. Öppna Downloader. Godkänn att den får komma åt filer om den frågar.
3. Skriv in koden **9538100** och tryck **Go**.
4. TV:n frågar om Downloader får installera appar → **Inställningar** → slå på **Tillåt från den här källan** → gå tillbaka.
5. Tryck **Installera** och sedan **Öppna**.
6. Skanna QR-koden på skärmen med mobilen och fyll i uppgifterna från din IPTV-leverantör. Klart!

Du kan ta bort Downloader efteråt om du vill.

**Uppdateringar** sköter appen själv: när det finns en ny version frågar den om du vill uppdatera. Första gången behöver du tillåta att Fullmoon IPTV får installera appar (samma ruta som i steg 4). Inställningar och Min lista finns kvar.

---

## För utvecklaren

- **Testversion:** varje ändring i koden på `main` byggs automatiskt som **Fullmoon BETA** (egen app, `se.skridelimate.tv.beta`) och läggs i releasen `beta`. Den når aldrig vännerna. Installeras via Downloader med
  `https://github.com/johanfroberg/fullmoon-iptv/releases/download/beta/FullmoonBETA.apk` och uppdaterar sig själv från samma ställe.
- **Till vännerna:** bara för hand – **Actions → Publicera till vänner → Run workflow**, med texten som ska visas i rutan "Ny version".
- Hemliga värden under *Settings → Secrets and variables → Actions*: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `TMDB_KEY`. Signeringsnyckeln ligger aldrig i repot.
