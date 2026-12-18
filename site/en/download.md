---
title: Download
description: "Download Kav (קו), the free public transport app for Israel, for Android: live buses, trip planning and an offline map. As an APK, or via F-Droid or Obtainium."
aside: false
editLink: false
---

# Download Kav

For Android 8.0 or newer.

<div class="kav-download">
  <DownloadButton caption />
</div>

## F-Droid and Obtainium {#obtainium}

<div class="kav-stores">
  <a class="kav-button kav-button--store" href="https://fdroid.link/#https://imnoammm.github.io/kav-fdroid/repo?fingerprint=01A2D98E221F2F0F7AE6211094D65D2E99BE2D7C2254B2264606E6BFD02B0D88"><img src="/img/fdroid.svg" alt="" width="22" height="22"><span>Add to F-Droid</span></a>
  <a class="kav-button kav-button--store" href="obtainium://app/%7B%22id%22%3A%22uk.noammm.kav%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2FImNoammm%2FKav%22%2C%22author%22%3A%22ImNoammm%22%2C%22name%22%3A%22Kav%22%2C%22additionalSettings%22%3A%22%7B%5C%22apkFilterRegEx%5C%22%3A%5C%22%5Ekav-%5B0-9.%5D%2B%5C%5C%5C%5C.apk%24%5C%22%7D%22%7D"><img src="/img/obtainium.svg" alt="" width="22" height="22"><span>Add to Obtainium</span></a>
</div>

<div class="kav-manual">

::: details Add it to F-Droid by hand
Address: `https://imnoammm.github.io/kav-fdroid/repo`

Fingerprint: `01A2D98E221F2F0F7AE6211094D65D2E99BE2D7C2254B2264606E6BFD02B0D88`
:::

</div>

## Check it's the real one

GitHub builds every APK from the code in the repository and signs a record of it. With the
[GitHub CLI](https://cli.github.com) you can check the file you downloaded came from there:

```sh
gh attestation verify kav-<version>.apk --repo ImNoammm/kav
```

## Version history

<ReleaseList />
