---
title: להורדה
description: "להורדה: Kav, אפליקציית תחבורה ציבורית חינמית לאנדרואיד עם אוטובוסים בזמן אמת, תכנון מסלול ומפה שעובדת בלי קליטה."
aside: false
editLink: false
---

# להוריד את Kav

לאנדרואיד 8.0 ומעלה.

<div class="kav-download">
  <DownloadButton caption />
</div>

## F-Droid או Obtainium {#obtainium}

<div class="kav-stores">
  <a href="https://fdroid.link/#https://imnoammm.github.io/kav-fdroid/repo?fingerprint=01A2D98E221F2F0F7AE6211094D65D2E99BE2D7C2254B2264606E6BFD02B0D88"><img alt="להוסיף לF-Droid" src="/img/badge_fdroid.svg" width="225" height="40"></a>
  <a href="obtainium://app/%7B%22id%22%3A%22uk.noammm.kav%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2FImNoammm%2FKav%22%2C%22author%22%3A%22ImNoammm%22%2C%22name%22%3A%22Kav%22%2C%22additionalSettings%22%3A%22%7B%5C%22apkFilterRegEx%5C%22%3A%5C%22%5Ekav-%5B0-9.%5D%2B%5C%5C%5C%5C.apk%24%5C%22%7D%22%7D"><img alt="להוסיף לObtainium" src="/img/badge_obtainium.svg" width="254" height="40"></a>
</div>

<div class="kav-manual">

להוספה ידנית של המאגר של Kav ב<span class="kav-nowrap">F-Droid</span>: הכתובת `https://imnoammm.github.io/kav-fdroid/repo` וטביעת האצבע
`01A2D98E221F2F0F7AE6211094D65D2E99BE2D7C2254B2264606E6BFD02B0D88`.

</div>

## לוודא שזה הקובץ המקורי

GitHub בונה כל APK ישר מהקוד שבמאגר, וחותם על רישום של הבנייה. ככה אפשר לבדוק עם [GitHub CLI](https://cli.github.com)
שהקובץ שהורדתם באמת הגיע משם:

```sh
gh attestation verify kav-<version>.apk --repo ImNoammm/kav
```

## כל הגרסאות

<ReleaseList />
