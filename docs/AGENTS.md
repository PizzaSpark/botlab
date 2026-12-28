# Fumadocs

This site is built with [Fumadocs](https://fumadocs.dev) on TanStack Start. The APIs and conventions of Fumadocs may differ from your training data, so check its docs for the task at hand:

- Writing pages: https://fumadocs.dev/docs/tanstack-start/markdown.md
- Organizing pages and folders: https://fumadocs.dev/docs/tanstack-start/page-conventions.md
- Customizing the UI: https://fumadocs.dev/docs/tanstack-start/guides/customize-ui.md
- Changing the theme and colors: https://fumadocs.dev/docs/ui/theme.md
- Upgrading Fumadocs: https://fumadocs.dev/docs/tanstack-start/upgrade.md
- Other tasks: https://fumadocs.dev/llms.txt lists every docs page.

Don't link to `/llms.txt` or `/llms-full.txt` from a page: Vercel's build follows the link and fails. Check with
`VERCEL=1 pnpm build` before pushing.
