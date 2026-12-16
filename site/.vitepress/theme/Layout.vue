<script setup lang="ts">
import { computed, onMounted, ref, watchEffect } from 'vue'
import { useData, useRoute } from 'vitepress'
import DefaultTheme, { useSidebar } from 'vitepress/theme-without-fonts'

const { page, frontmatter, theme, lang } = useData()
watchEffect(() => {
  theme.value.i18nRouting = !!frontmatter.value.translated
})
// The same page in the other language, or the other language's home when this page has no twin.
const languageLink = computed(() => {
  const path = page.value.relativePath.replace(/^en\//, '').replace(/(?:index)?\.md$/, '')
  if (lang.value === 'he') return '/en/' + path
  return frontmatter.value.translated ? '/' + path : '/'
})
// VitePress adds the bar with "On this page" only once the page runs and finds its headings, which on a page without a
// sidebar pushed everything under it down. Such a page keeps the bar's place from the start (style.css).
const { hasSidebar } = useSidebar()
const outlineBar = computed(() => (frontmatter.value.layout ?? 'doc') === 'doc' && frontmatter.value.outline !== false
  && !hasSidebar.value && page.value.headers.length > 0)
// A page that reads its link (keepQuery, the add-source page) keeps it in the other language too.
const route = useRoute()
const query = ref('')
onMounted(() => watchEffect(() => {
  query.value = frontmatter.value.keepQuery && route.path ? location.search : ''
}))
</script>

<template>
  <DefaultTheme.Layout :class="{ 'kav-outline-bar': outlineBar }">
    <template #nav-bar-content-after>
      <a class="kav-language-switch" :href="languageLink + query" :lang="lang === 'he' ? 'en' : 'he'" :dir="lang === 'he' ? 'ltr' : 'rtl'">
        {{ lang === 'he' ? 'English' : 'עברית' }}
      </a>
    </template>
  </DefaultTheme.Layout>
</template>
