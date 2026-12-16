---
title: Download
description: "Download Kav (קו), the free public transport app for Israel, for Android: live buses, trip planning and an offline map. As an APK, or through F-Droid or Obtainium."
aside: false
editLink: false
---

# Download Kav

For Android 8.0 or newer.

<div class="kav-download">
  <DownloadButton caption />
</div>

## F-Droid and Obtainium {#obtainium}

**F-Droid:** open [Kav's repository](https://fdroid.link/#https://imnoammm.github.io/kav-fdroid/repo?fingerprint=01A2D98E221F2F0F7AE6211094D65D2E99BE2D7C2254B2264606E6BFD02B0D88) on your phone and tap Add. Or, in F-Droid's settings, add the address
`https://imnoammm.github.io/kav-fdroid/repo` with the fingerprint
`01A2D98E221F2F0F7AE6211094D65D2E99BE2D7C2254B2264606E6BFD02B0D88`.

**Obtainium:**

<a href="obtainium://app/%7B%22id%22%3A%22uk.noammm.kav%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2FImNoammm%2FKav%22%2C%22author%22%3A%22ImNoammm%22%2C%22name%22%3A%22Kav%22%2C%22additionalSettings%22%3A%22%7B%5C%22apkFilterRegEx%5C%22%3A%5C%22%5Ekav-%5B0-9.%5D%2B%5C%5C%5C%5C.apk%24%5C%22%7D%22%7D"><img alt="Get it on Obtainium" src="/img/badge_obtainium.png" style="height:48px;width:auto"></a>

## Check it's the real one

GitHub builds every APK from the code in the repository and signs a record of it. With the
[GitHub CLI](https://cli.github.com) you can check the file you downloaded came from there:

```sh
gh attestation verify kav-<version>.apk --repo ImNoammm/kav
```

## Version history

<ReleaseList />
