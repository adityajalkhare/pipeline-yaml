/**
 * Error-line highlighting and live YAML validation for the Replay YAML
 * CodeMirror editor.
 */
(function () {
  'use strict';

  Behaviour.specify('TEXTAREA[name="yaml"].codemirror', 'yaml-error-highlight', 100, textarea => {
    const cm = textarea.codemirrorObject;
    if (!cm) return;

    // -- Error-line highlighting from server-side validation errors --
    const errAlert = document.querySelector('.jenkins-alert-danger');
    if (errAlert) {
      const errText = errAlert.textContent || '';
      const allMatches = errText.match(/line[:\s]+(\d+)/gi);
      if (allMatches && allMatches.length > 0) {
        const lastMatch = allMatches[allMatches.length - 1];
        const digitMatch = lastMatch.match(/(\d+)/);
        if (digitMatch) {
          const errLine  = parseInt(digitMatch[1], 10);
          const lineIndex = errLine - 1;
          if (lineIndex >= 0 && lineIndex < cm.lineCount()) {
            cm.addLineClass(lineIndex, 'background', 'yaml-error-line');
            cm.addLineClass(lineIndex, 'gutter', 'yaml-error-line-gutter');
            cm.scrollIntoView({line: lineIndex, ch: 0}, 100);
          }
        }
      }
    }

    // -- Live validation via doCheckYaml --
    const statusDiv = document.getElementById('yaml-validation-status');
    if (!statusDiv) return;

    const checkUrl = statusDiv.getAttribute('data-check-url');
    if (!checkUrl) return;

    let timer = null;
    let lastValidated = '';

    const validate = () => {
      const value = cm.getValue();
      if (value === lastValidated) return;
      lastValidated = value;

      if (!value.trim()) { statusDiv.innerHTML = ''; return; }

      const crumbHeader = document.head.getAttribute('data-crumb-header');
      const crumbValue  = document.head.getAttribute('data-crumb-value');
      const headers = { 'Content-Type': 'application/x-www-form-urlencoded' };
      if (crumbHeader && crumbValue) headers[crumbHeader] = crumbValue;

      fetch(checkUrl + '?value=' + encodeURIComponent(value), {
        method: 'POST', headers, credentials: 'same-origin'
      }).then(resp => resp.text())
        .then(html => { statusDiv.innerHTML = html; })
        .catch(() => { statusDiv.innerHTML = ''; });
    };

    cm.on('changes', () => {
      if (timer) clearTimeout(timer);
      timer = setTimeout(validate, 800);
    });
  });
})();
