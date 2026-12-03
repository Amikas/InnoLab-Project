// @vitest-environment node
import { expect, it } from "vitest"
import { sanitizeHtml } from "./sanitize"

it("keeps the lesson structure and code-block classes while removing active elements", () => {
  const html = '<h2 style="display:none">Example</h2><pre><code class="language-java vulnerable">example</code></pre>'
    + '<script>example</script><iframe title="External content"></iframe><form><input name="field"></form>'

  expect(sanitizeHtml(html)).toBe(
    '<h2>Example</h2><pre><code class="language-java vulnerable">example</code></pre>',
  )
})
