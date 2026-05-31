(function() {
  const head   = document.head;
  const base   = (head.getAttribute('data-rooturl') || '') + '/pipeline-yaml/';
  const INDENT = '  ';

  // -- Tab switching --------------------------------------------------------
  document.querySelectorAll('.yaml-tools-tab').forEach(tab => {
    tab.addEventListener('click', () => {
      document.querySelectorAll('.yaml-tools-tab').forEach(t => {
        t.classList.remove('jenkins-button--primary');
        t.setAttribute('aria-selected', 'false');
      });
      tab.classList.add('jenkins-button--primary');
      tab.setAttribute('aria-selected', 'true');
      document.querySelectorAll('.yaml-tools-panel').forEach(p => { p.style.display = 'none'; });
      document.getElementById('panel-' + tab.dataset.tab).style.display = '';
    });
  });

  // -- Tab / Shift+Tab indentation support ----------------------------------
  const addTabSupport = textarea => {
    textarea.addEventListener('keydown', function(e) {
      if (e.key !== 'Tab') return;
      e.preventDefault();
      const start = this.selectionStart, end = this.selectionEnd, value = this.value;
      if (start === end && !e.shiftKey) {
        this.value = value.substring(0, start) + INDENT + value.substring(end);
        this.selectionStart = this.selectionEnd = start + INDENT.length;
        return;
      }
      const lineStart = value.lastIndexOf('\n', start - 1) + 1;
      let lineEnd = value.indexOf('\n', end);
      if (lineEnd < 0) lineEnd = value.length;
      let lines = value.substring(lineStart, lineEnd).split('\n');
      if (e.shiftKey) {
        lines = lines.map(line => {
          let r = 0;
          while (r < INDENT.length && line.charAt(r) === ' ') r++;
          return line.substring(r);
        });
      } else {
        lines = lines.map(line => INDENT + line);
      }
      const newBlock = lines.join('\n');
      this.value = value.substring(0, lineStart) + newBlock + value.substring(lineEnd);
      this.selectionStart = lineStart;
      this.selectionEnd = lineStart + newBlock.length;
    });
  };
  addTabSupport(document.getElementById('yaml-input'));
  addTabSupport(document.getElementById('groovy-input'));

  // -- Shared helpers -------------------------------------------------------
  const postHeaders = () => {
    const h = {'Content-Type': 'application/x-www-form-urlencoded'};
    const crumbHeader = head.getAttribute('data-crumb-header');
    const crumbValue  = head.getAttribute('data-crumb-value');
    if (crumbHeader && crumbValue) h[crumbHeader] = crumbValue;
    return h;
  };

  const escapeHtml = s => {
    const d = document.createElement('div');
    d.appendChild(document.createTextNode(s));
    return d.innerHTML;
  };

  const handleErrorResponse = r => {
    const ct = r.headers.get('content-type') || '';
    if (ct.indexOf('application/json') >= 0)
      return r.json().then(j => j.error || JSON.stringify(j));
    return r.text().then(t => {
      const tmp = document.createElement('textarea');
      tmp.innerHTML = t.replace(/<[^>]+>/g, ' ');
      return tmp.value.replace(/\s+/g, ' ').trim().substring(0, 500);
    });
  };

  // -- Copy button ----------------------------------------------------------
  const fallbackCopy = text => {
    const ta = document.createElement('textarea');
    ta.value = text;
    ta.style.position = 'fixed';
    ta.style.opacity = '0';
    document.body.appendChild(ta);
    ta.select();
    document.execCommand('copy');
    document.body.removeChild(ta);
  };

  const setupCopyBtn = (btnId, sourceId) => {
    const btn = document.getElementById(btnId);
    const src = document.getElementById(sourceId);
    btn.addEventListener('click', () => {
      const text = src.tagName === 'TEXTAREA' ? (src.value || '') : (src.textContent || '');
      const onCopied = () => {
        btn.classList.add('yaml-copy-btn--copied');
        setTimeout(() => btn.classList.remove('yaml-copy-btn--copied'), 1500);
      };
      if (navigator.clipboard && navigator.clipboard.writeText) {
        navigator.clipboard.writeText(text).then(onCopied).catch(() => { fallbackCopy(text); onCopied(); });
      } else {
        fallbackCopy(text); onCopied();
      }
    });
  };

  setupCopyBtn('btn-copy-input',   'yaml-input');
  setupCopyBtn('btn-copy-groovy',  'groovy-input');
  setupCopyBtn('btn-copy-output',  'output-area');
  setupCopyBtn('btn-copy-convert', 'convert-output');

  const enableCopyBtn = btnId => { document.getElementById(btnId).disabled = false; };

  const setError = (el, msg) => {
    el.className = 'yaml-preview-output yaml-preview-error';
    el.textContent = 'Error: ' + msg;
  };

  const postForText = (endpoint, param, inputId, outId, copyBtnId, loadingText) => {
    const out = document.getElementById(outId);
    out.className = 'yaml-preview-output';
    out.textContent = loadingText;
    fetch(base + endpoint, {
      method: 'POST', headers: postHeaders(),
      body: param + '=' + encodeURIComponent(document.getElementById(inputId).value)
    }).then(r => {
      if (r.ok) return r.text().then(t => { out.textContent = t; enableCopyBtn(copyBtnId); });
      return handleErrorResponse(r).then(msg => setError(out, msg));
    }).catch(e => setError(out, e.toString()));
  };

  // -- Tab 1: YAML → Groovy ------------------------------------------------
  document.getElementById('btn-generate').addEventListener('click', () => {
    postForText('generate', 'yaml', 'yaml-input', 'output-area', 'btn-copy-output', 'Generating...');
  });

  document.getElementById('btn-validate').addEventListener('click', () => {
    const out = document.getElementById('output-area');
    out.className = 'yaml-preview-output';
    out.textContent = 'Validating...';
    fetch(base + 'validate', {
      method: 'POST', headers: postHeaders(),
      body: 'yaml=' + encodeURIComponent(document.getElementById('yaml-input').value)
    }).then(r => {
      if (!r.ok) return handleErrorResponse(r).then(msg => { setError(out, msg); return null; });
      return r.json();
    }).then(issues => {
      if (!issues) return;
      if (issues.length === 0) {
        out.className = 'yaml-preview-output yaml-preview-success';
        out.textContent = '\u2713 YAML is valid. No issues found.';
        enableCopyBtn('btn-copy-output');
      } else {
        let html = '<table class="jenkins-table yaml-preview-issues">'
          + '<thead><tr><th>Severity</th><th>Line</th><th>Path</th><th>Message</th></tr></thead><tbody>';
        issues.forEach(i => {
          const cls = i.severity === 'ERROR' ? 'yaml-issue-error'
                    : i.severity === 'WARNING' ? 'yaml-issue-warning' : 'yaml-issue-info';
          html += '<tr class="' + cls + '"><td>' + escapeHtml(i.severity)
            + '</td><td>' + escapeHtml(String(i.line || '-'))
            + '</td><td>' + escapeHtml(i.path || '')
            + '</td><td>' + escapeHtml(i.message) + '</td></tr>';
        });
        html += '</tbody></table>';
        out.className = 'yaml-preview-output';
        out.innerHTML = html;
        enableCopyBtn('btn-copy-output');
      }
    }).catch(e => setError(out, e.toString()));
  });

  // -- Tab 2: Groovy → YAML ------------------------------------------------
  document.getElementById('btn-convert').addEventListener('click', () => {
    const useAst = document.getElementById('chk-ast-engine').checked;
    const engineParam = useAst ? '&engine=ast' : '';
    const out = document.getElementById('convert-output');
    out.className = 'yaml-preview-output';
    out.textContent = 'Converting...';
    fetch(base + 'groovyToYaml', {
      method: 'POST', headers: postHeaders(),
      body: 'groovy=' + encodeURIComponent(document.getElementById('groovy-input').value) + engineParam
    }).then(r => {
      if (r.ok) return r.text().then(t => { out.textContent = t; enableCopyBtn('btn-copy-convert'); });
      return handleErrorResponse(r).then(msg => setError(out, msg));
    }).catch(e => setError(out, e.toString()));
  });
})();
