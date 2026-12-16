---
title: רישיון
description: "Kav היא תוכנה חופשית ברישיון GNU General Public License, גרסה 3. בדף גם הפרויקטים והנתונים שהיא בנויה עליהם."
---

# רישיון

Kav, גם האפליקציה וגם השרת, היא תוכנה חופשית ברישיון
[GNU General Public License, גרסה 3](https://github.com/ImNoammm/kav/blob/main/LICENSE).
אפשר להשתמש בה, ללמוד איך היא עובדת, לשנות אותה ולהפיץ אותה. אם מפיצים גרסה ששיניתם, היא צריכה להישאר באותו רישיון,
יחד עם קוד המקור שלה.

## על מה Kav בנויה {#built-with}

- נתוני המפה © תורמי [OpenStreetMap](https://www.openstreetmap.org/copyright), מהבנייה של
  [Protomaps](https://protomaps.com), והמפה מוצגת עם [MapLibre](https://maplibre.org). תמונות הלוויין מEsri.
- עיריית תל אביב מספקת את נתוני נעים בסופ״ש. עיריית רמת גן וHopOn מספקות את לוח הזמנים ואת הדיווחים בזמן אמת של סבבוס.
- לוחות הזמנים והאוטובוסים בזמן אמת מגיעים ממשרד התחבורה. [OpenTripPlanner](https://github.com/opentripplanner/OpenTripPlanner)
  מתכנן מסלולים על בסיס לוח הזמנים הזה וOpenStreetMap.
- העומס של Kav סופר את תיקופי הרב-קו של משרד התחבורה לפי קו ושעה, מ-[data.gov.il](https://data.gov.il/dataset/tikufim-2021).
- הshaders של הזכוכית הנוזלית לקוחים מ-[AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass)
  של Kyant0 (רישיון Apache 2.0).
- הוראות החיפוש של מקומות לקוחות מ-[Vela Maps](https://github.com/PimpinPumpkin/Vela) (GPL-3.0). גם ההתראות מGoogle
  והעומס פונים לGoogle Maps כמו שGoogleSession וBrowserHeaders של Vela עושים.
- התראות הקווים מתורגמות לאנגלית עם [opus-mt-tc-big-he-en](https://huggingface.co/Helsinki-NLP/opus-mt-tc-big-he-en)
  של Helsinki-NLP (OPUS-MT, CC-BY 4.0), שרץ על [CTranslate2](https://github.com/OpenNMT/CTranslate2) (MIT).
- צבעי המפעילים מגיעים מענף route_colors של [@szaionz](https://github.com/szaionz).
- סוג האוטובוס של אוטובוס בזמן אמת מגיע מהקובץ של משרד התחבורה על האוטובוסים של המפעילים, מ-[data.gov.il](https://data.gov.il/dataset/bus_fleet).
- דף ההגדרה של השרת שלכם משתמש ב-[htmx](https://htmx.org) (0BSD)
  וב-[QR Code Generator](https://github.com/kazuhikoarase/qrcode-generator) של Kazuhiko Arase (MIT).
- האתר הזה בנוי עם [VitePress](https://vitepress.dev) (MIT).
