import { existsSync, mkdirSync, writeFileSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { defineConfig } from 'vitepress'
import { he, searchHebrew } from './he'
import releases from './theme/releases.data'

const GITHUB = 'https://github.com/ImNoammm/kav'
const DESCRIPTION = 'Public transport in Israel, without the ads, the account or the tracking.'

// What search results show for the pages copied in at build time (the server's docs by sync-docs.mjs, the extension
// kit's by kit-docs.mjs), which carry no description of their own. Each says what its page says.
const DOC_DESCRIPTIONS: Record<string, string> = {
  'docs/api.md': 'הAPI של השרת של Kav, גרסה 1: כל מה שהאפליקציה שואלת את השרת, בשביל מי שמריץ עותק של השרת של Kav או כותב שרת משלו.',
  'en/docs/api.md': "Kav's server API, version 1: everything the Kav app asks a server, for anyone running a copy of Kav's server or writing one of their own.",
  'docs/live-sources.md': 'מאיפה מגיעים האוטובוסים בזמן אמת בKav: השירות של משרד התחבורה, או כל מקור SIRI StopMonitoring משלכם שמחברים לשרת של Kav.',
  'en/docs/live-sources.md': "Where Kav's live buses come from: the Ministry of Transport's real-time service, or any SIRI StopMonitoring source of your own on Kav's server.",
  'docs/planner.md': 'להחליף את OpenTripPlanner שהשרת של Kav מתכנן איתו נסיעות במתכנן משלכם: OpenTripPlanner משלכם או מתכנן שכתבתם, ואיך לבדוק אותו.',
  'en/docs/planner.md': "Swap the OpenTripPlanner that Kav's server plans trips with for a planner of your own: your own OpenTripPlanner or one you wrote, and how to check it.",
  'docs/predictor.md': 'איך השרת של Kav חוזה מתי כל אוטובוס, רכבת ורכבת קלה יגיעו לכל תחנה, ואיך להריץ במקומו מודל או חיזוי משלכם.',
  'en/docs/predictor.md': "How Kav's server predicts when each bus, train and light rail is due at each stop, and how to run a model or a predictor of your own in its place.",
  'docs/self-hosting.md': 'להריץ את השרת של Kav על מחשב שלכם עם Docker Compose: אוטובוסים בזמן אמת, תכנון מסלולים, זמני הגעה ולוח הזמנים השבועי, עם דף הגדרה בדפדפן.',
  'en/docs/self-hosting.md': "Run your own copy of Kav's server with Docker Compose: live buses, the trip planner, arrival times and the week's timetable, set up from your browser.",
  'docs/training.md': 'לאמן מודל משלכם לחיזוי זמני ההגעה של Kav, מההיסטוריה של השרת שלכם: מתי כל אוטובוס עבר בכל תחנה. צעד אחרי צעד.',
  'en/docs/training.md': "Train a model of your own for Kav's arrival time predictor from your server's history of when each bus passed each stop, step by step.",
  'en/docs/extensions/agent.md': 'Everything an AI coding agent needs to build an extension for Kav, the Android transit app for Israel, in one file.',
  'en/docs/extensions/format.md': 'The bundle format of Kav extensions: what kavx bundle writes and what Kav reads, every number and rule, taken from Kav\'s own code.',
  'en/docs/extensions/hooks.md': 'Every hook a Kav extension can provide with Kav.provide, every field Kav hands it and every answer it may give, taken from Kav\'s own code.',
  'en/docs/extensions/native.md': "Write a Kav extension in Kotlin or Java against Kav's small API: cards on Kav's screens and screens of your own, built by the kit into one bundle.",
  'en/docs/extensions/riders-wording.md': 'The exact words Kav uses for things, in English and Hebrew, for telling riders how to use your extension.',
  'en/docs/extensions/screens.md': "What a Kav extension can show on Kav's screens: cards, pages, settings, the Home body, themes and home screen widgets.",
  'en/docs/extensions/starter.md': "One Kav extension in one Kotlin file, to copy and rename: the Kotlin starter that comes with Kav's developer kit.",
  'en/docs/extensions/template.md': 'A GitHub repository ready to be a Kav extension source: one extension, a README for riders, and a workflow that builds the bundle for each release.',
  'en/docs/extensions/testing.md': 'Testing a Kav extension in three steps: an extension is Android code, so it runs only inside Kav.',
  'en/docs/extensions/what-riders-see.md': 'What Kav tells riders about your extension when they add your source and on its page, and where each of those lines comes from.',
}

function githubSlug(text: string) {
  return text.trim().toLowerCase().replace(/[^\p{L}\p{N}\s_-]/gu, '').replace(/\s/g, '-')
}

// A file at an old address that sends the browser on to the page's new address, with the same ?query and #hash. Search
// engines read the instant refresh as a permanent move.
function forward(to: string, lang: string) {
  const url = `https://kavapp.link${to}`
  return `<!doctype html>
<html lang="${lang}"${lang === 'he' ? ' dir="rtl"' : ''}><head><meta charset="utf-8">
<title>Kav</title>
<link rel="canonical" href="${url}">
<script>location.replace(${JSON.stringify(to)} + location.search + location.hash)</script>
<meta http-equiv="refresh" content="0; url=${to}">
</head><body><a href="${to}">${url}</a></body></html>
`
}

// kavapp.link/apk, which the README's Download APK button links to: straight on to the newest release's APK, or to the
// releases page when the build couldn't ask GitHub, so the address always leads somewhere.
function apkPage(to: string) {
  return `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex">
<title>Download Kav</title>
<meta http-equiv="refresh" content="0; url=${to}">
<script>location.replace(${JSON.stringify(to)})</script>
<style>
  body { margin: 0; padding: 64px 24px; font: 16px/1.5 system-ui, sans-serif; text-align: center; color: #1b1b1f; background: #fff; }
  a { color: #3451b2; }
  .get { display: inline-block; margin: 8px 0 24px; padding: 12px 24px; border-radius: 24px; background: #8e3cc4; color: #fff; font-weight: 600; text-decoration: none; }
  @media (prefers-color-scheme: dark) { body { color: #dfdfd6; background: #1b1b1f; } a { color: #a8b1ff; } a.get { color: #fff; } }
</style>
</head>
<body>
<p>Downloading Kav…</p>
<p lang="he" dir="rtl">מורידים את Kav…</p>
<a class="get" href="${to}">Download APK · להורדה</a>
<p><a href="/en/download">Other ways to get Kav</a> · <a href="/download" lang="he" dir="rtl">דרכים אחרות להוריד את Kav</a></p>
</body>
</html>
`
}

// Pages that ask search engines not to index them (noindex in their front matter), by their address without the leading
// slash. The sitemap leaves them out, since a sitemap should list only pages meant to be found.
const unlisted = new Set<string>()

export default defineConfig({
  lang: 'en',
  // Hebrew at the root, English under /en/. The theme settings below are the English ones; he.ts holds the Hebrew.
  locales: { root: he, en: { label: 'English', lang: 'en', dir: 'ltr' } },
  title: 'Kav',
  description: DESCRIPTION,
  cleanUrls: true,
  // Light or dark as the device is, with no switch of its own.
  appearance: 'force-auto',
  lastUpdated: false,
  // extensions/ holds the community list's data and notes (extensions/README.md), not pages.
  srcExclude: ['README.md', 'extensions/**'],
  head: [
    ['link', { rel: 'icon', href: '/favicon.ico', sizes: '32x32' }],
    ['link', { rel: 'icon', href: '/img/icon.svg', type: 'image/svg+xml' }],
    ['link', { rel: 'apple-touch-icon', href: '/img/apple-touch-icon.png' }],
    ['meta', { name: 'theme-color', content: '#ffffff', media: '(prefers-color-scheme: light)' }],
    ['meta', { name: 'theme-color', content: '#000000', media: '(prefers-color-scheme: dark)' }],
    ['meta', { property: 'og:type', content: 'website' }],
    ['meta', { property: 'og:site_name', content: 'Kav' }],
    // The link preview: the last frame of Kav's trailer (.github/trailer.jpg), wide enough for WhatsApp and Telegram to
    // show it large.
    ['meta', { property: 'og:image', content: 'https://kavapp.link/img/preview.jpg' }],
    ['meta', { property: 'og:image:type', content: 'image/jpeg' }],
    ['meta', { property: 'og:image:width', content: '1280' }],
    ['meta', { property: 'og:image:height', content: '720' }],
    ['meta', { name: 'twitter:card', content: 'summary_large_image' }],
  ],
  transformPageData(page, { siteConfig }) {
    const path = '/' + page.relativePath.replace(/(?:index)?\.md$/, '')
    const hebrew = !page.relativePath.startsWith('en/')
    // The page's file in Hebrew, at the root of site/; its English twin is the same file under site/en/.
    const file = page.relativePath.replace(/^en\//, '')
    const hebrewPath = '/' + file.replace(/(?:index)?\.md$/, '')
    // A page is translated when both languages have it. The language link in Layout.vue reads this too.
    const translated = existsSync(join(siteConfig.srcDir, file)) && existsSync(join(siteConfig.srcDir, 'en', file))
    page.frontmatter.translated = translated
    page.frontmatter.head ??= []
    if (page.frontmatter.head.some(([tag, attrs]) => tag === 'meta' && attrs?.name === 'robots' && /noindex/.test(attrs.content))) {
      unlisted.add(path.slice(1))
    }
    page.frontmatter.head.push(['link', { rel: 'canonical', href: `https://kavapp.link${path}` }])
    if (translated) {
      for (const [lang, href] of [['he', hebrewPath], ['en', '/en' + hebrewPath], ['x-default', hebrewPath]]) {
        page.frontmatter.head.push(['link', { rel: 'alternate', hreflang: lang, href: `https://kavapp.link${href}` }])
      }
    }
    if (!page.frontmatter.description && DOC_DESCRIPTIONS[page.relativePath]) {
      page.description = page.frontmatter.description = DOC_DESCRIPTIONS[page.relativePath]
    }
    const title = page.frontmatter.title || page.title
    page.frontmatter.head ??= []
    page.frontmatter.head.push(
      ['meta', { property: 'og:title', content: title && title !== 'Kav' ? `${title} · Kav` : 'Kav' }],
      ['meta', { property: 'og:description', content: page.frontmatter.description || page.description || DESCRIPTION }],
      ['meta', { property: 'og:url', content: `https://kavapp.link${path}` }],
      ['meta', { property: 'og:locale', content: hebrew ? 'he_IL' : 'en_US' }],
      ['meta', { property: 'og:image:alt', content: hebrew
        ? 'הסמל של Kav, ומתחתיו: Free. Open source. No ads, ever.'
        : "Kav's icon, above the words: Free. Open source. No ads, ever." }],
    )
    // On the home pages, what search engines read as the site's name (Kav, and קו in Hebrew) and as the app.
    if (file === 'index.md') page.frontmatter.head.push(['script', { type: 'application/ld+json' }, JSON.stringify({
      '@context': 'https://schema.org',
      '@graph': [
        ...(hebrew ? [{
          '@type': 'WebSite', name: 'Kav', alternateName: ['קו', 'Kav app', 'קו תחבורה ציבורית'], url: 'https://kavapp.link/',
        }] : []),
        {
          '@type': 'SoftwareApplication', name: 'Kav', alternateName: 'קו', url: `https://kavapp.link${path}`,
          description: page.frontmatter.description, applicationCategory: 'TravelApplication',
          operatingSystem: 'Android 8.0 or newer', downloadUrl: `https://kavapp.link${hebrew ? '' : '/en'}/download`,
          image: 'https://kavapp.link/img/icon-512.png', inLanguage: ['he', 'en'], isAccessibleForFree: true,
          license: 'https://www.gnu.org/licenses/gpl-3.0.html', offers: { '@type': 'Offer', price: '0', priceCurrency: 'ILS' },
          sameAs: [GITHUB],
        },
      ],
    })])
  },
  // The old addresses keep working: the Hebrew pages were under /he/, and the extension kit's English-only pages were at
  // /docs/extensions/. Each gets a forwarding file, served for its address like any page; they aren't pages, so the
  // sitemap leaves them out.
  async buildEnd(siteConfig) {
    for (const page of siteConfig.pages) {
      const kit = page.startsWith('en/docs/extensions/')
      if (page.startsWith('en/') && !kit) continue
      const from = kit ? page.slice('en/'.length) : 'he/' + page
      const out = join(siteConfig.outDir, from.replace(/\.md$/, '.html'))
      mkdirSync(dirname(out), { recursive: true })
      writeFileSync(out, forward('/' + page.replace(/(?:index)?\.md$/, ''), kit ? 'en' : 'he'))
    }
    const latest = (await releases.load([]))[0]
    writeFileSync(join(siteConfig.outDir, 'apk.html'), apkPage(latest?.apk?.url ?? `${GITHUB}/releases/latest`))
  },
  // Every page shows Hebrew (the language link at least), so the Hebrew font is asked for with the page instead of
  // after the CSS: text set in it is in place at the first paint and doesn't move when the font arrives.
  transformHead({ assets }) {
    const font = assets.find((file) => /\/heebo-hebrew-wght-normal\.[\w-]+\.woff2$/.test(file))
    return font ? [['link', { rel: 'preload', href: font, as: 'font', type: 'font/woff2', crossorigin: '' }]] : []
  },
  sitemap: {
    hostname: 'https://kavapp.link',
    transformItems: (items) => items.filter((item) => !unlisted.has(item.url)),
  },
  // Heading ids as GitHub makes them, so the docs' own links (written for GitHub) work here too: "something's" is
  // "somethings", where VitePress's own would make "something-s".
  markdown: { anchor: { slugify: githubSlug }, headers: { slugify: githubSlug } },
  themeConfig: {
    // Its size in the page itself, so the bar doesn't move when the picture arrives.
    logo: { src: '/img/icon.svg', alt: '', width: 28, height: 28 },
    nav: [
      { text: 'Download', link: '/en/download' },
      { text: 'Docs', link: '/en/docs/', activeMatch: '^/en/docs/' },
      { text: 'Extensions', link: '/en/community' },
      { text: 'Privacy', link: '/en/privacy-policy' },
    ],
    socialLinks: [{ icon: 'github', link: GITHUB, ariaLabel: 'Kav on GitHub' }],
    sidebar: {
      '/en/docs/': [
        {
          text: 'Docs',
          items: [
            { text: 'Overview', link: '/en/docs/' },
            { text: 'For developers', link: '/en/docs/data' },
            { text: 'How Kav works', link: '/en/docs/how-it-works' },
            { text: 'Building from source', link: '/en/docs/building' },
            { text: 'License', link: '/en/docs/license' },
          ],
        },
        {
          text: 'Making extensions',
          items: [
            { text: 'Extensions', link: '/en/docs/extensions' },
            { text: 'Kotlin and Java', link: '/en/docs/extensions/native' },
            { text: 'The Kotlin starter', link: '/en/docs/extensions/starter' },
            { text: 'Hooks', link: '/en/docs/extensions/hooks' },
            { text: 'Screens', link: '/en/docs/extensions/screens' },
            { text: 'The bundle format', link: '/en/docs/extensions/format' },
            { text: 'What riders see', link: '/en/docs/extensions/what-riders-see' },
            { text: 'The words a rider meets', link: '/en/docs/extensions/riders-wording' },
            { text: 'Testing', link: '/en/docs/extensions/testing' },
            { text: 'The source template', link: '/en/docs/extensions/template' },
            { text: 'For your agent', link: '/en/docs/extensions/agent' },
          ],
        },
        {
          text: 'Your own server',
          items: [
            { text: 'Self-hosting', link: '/en/docs/self-hosting' },
            { text: 'Server API', link: '/en/docs/api' },
            { text: 'Live sources', link: '/en/docs/live-sources' },
            { text: 'A planner of your own', link: '/en/docs/planner' },
            { text: 'A predictor of your own', link: '/en/docs/predictor' },
            { text: 'Training a model', link: '/en/docs/training' },
          ],
        },
      ],
    },
    outline: { level: [2, 3], label: 'On this page' },
    search: { provider: 'local', options: { locales: { root: searchHebrew } } },
    editLink: {
      // The imported docs are edited where they live in the repo, not in site/docs. (This runs in the browser on its
      // own, so it can't use GITHUB.)
      pattern: ({ filePath, frontmatter }) =>
        `https://github.com/ImNoammm/kav/edit/main/${frontmatter.source || 'site/' + filePath}`,
      text: 'Edit this page on GitHub',
    },
    docFooter: { prev: 'Previous', next: 'Next' },
    externalLinkIcon: false,
    footer: {
      message:
        `<a href="${GITHUB}">Source</a> · <a href="${GITHUB}/issues">Report an issue</a> · ` +
        `<a href="/en/privacy-policy">Privacy</a> · <a href="/en/docs/license">GPL-3.0</a> · ` +
        `<a href="https://www.buymeacoffee.com/Noamm">Buy me a coffee</a>`,
    },
  },
})
