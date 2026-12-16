import { existsSync, mkdirSync, writeFileSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { defineConfig } from 'vitepress'
import { he, searchHebrew } from './he'

const GITHUB = 'https://github.com/ImNoammm/kav'
const DESCRIPTION = 'Public transport in Israel, without the ads, the account or the tracking.'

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
    ['meta', { property: 'og:image', content: 'https://kavapp.link/img/icon-512.png' }],
    ['meta', { name: 'twitter:card', content: 'summary' }],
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
    const title = page.frontmatter.title || page.title
    page.frontmatter.head ??= []
    page.frontmatter.head.push(
      ['meta', { property: 'og:title', content: title && title !== 'Kav' ? `${title} · Kav` : 'Kav' }],
      ['meta', { property: 'og:description', content: page.frontmatter.description || page.description || DESCRIPTION }],
      ['meta', { property: 'og:url', content: `https://kavapp.link${path}` }],
      ['meta', { property: 'og:locale', content: hebrew ? 'he_IL' : 'en_US' }],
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
  buildEnd(siteConfig) {
    for (const page of siteConfig.pages) {
      const kit = page.startsWith('en/docs/extensions/')
      if (page.startsWith('en/') && !kit) continue
      const from = kit ? page.slice('en/'.length) : 'he/' + page
      const out = join(siteConfig.outDir, from.replace(/\.md$/, '.html'))
      mkdirSync(dirname(out), { recursive: true })
      writeFileSync(out, forward('/' + page.replace(/(?:index)?\.md$/, ''), kit ? 'en' : 'he'))
    }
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
