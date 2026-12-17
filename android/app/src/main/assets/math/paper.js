"use strict";
const paper = document.getElementById("paper");
function reflow() {
  document.title = "height-" + Math.ceil(paper.getBoundingClientRect().height);
}
for (const part of paper.children) {
  if (!part.hasAttribute("data-tex")) continue;
  try {
    katex.render(part.dataset.tex, part, {
      displayMode: part.classList.contains("display"), trust: false, throwOnError: true,
      maxExpand: 200, maxSize: 12, strict: "ignore", output: "htmlAndMathml"
    });
  } catch (_) {
    part.textContent = part.dataset.raw;
  }
}
// Bind a visual selection to source offsets. Any fraction or matrix touched
// by the selection is included once as a complete expression.
window.selectedSource = function() {
  const sel = window.getSelection();
  if (!sel || !sel.rangeCount || sel.isCollapsed) return "";
  const range = sel.getRangeAt(0);
  if (!paper.contains(range.commonAncestorContainer)) return "";
  let result = "";
  for (const part of paper.children) {
    if (!range.intersectsNode(part)) continue;
    if (part.hasAttribute("data-raw")) {
      result += part.dataset.raw;
    } else {
      const node = part.firstChild;
      if (!node) continue;
      const a = range.startContainer === node ? range.startOffset : 0;
      const b = range.endContainer === node ? range.endOffset : node.length;
      result += node.data.slice(a,b);
    }
  }
  return result;
};
reflow();
document.fonts.ready.then(reflow);
if ("ResizeObserver" in window) new ResizeObserver(reflow).observe(paper);
window.addEventListener("resize",reflow);
