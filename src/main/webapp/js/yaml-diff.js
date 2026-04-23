/**
 * YAML Diff page interactivity:
 * - Copy Original / Copy Replayed buttons
 * - Column-level text selection (selecting one side doesn't select the other)
 */
(function () {
  'use strict';

  const wrapper = document.querySelector('.yaml-diff-wrapper');
  if (!wrapper) return;

  // -- Copy buttons ----------------------------------------------------------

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

  const copyToClipboard = (text, btn) => {
    const onCopied = () => {
      btn.classList.add('yaml-copy-btn--copied');
      setTimeout(() => btn.classList.remove('yaml-copy-btn--copied'), 1500);
    };
    if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard.writeText(text).then(onCopied).catch(() => { fallbackCopy(text); onCopied(); });
    } else {
      fallbackCopy(text); onCopied();
    }
  };

  const btnOriginal = document.getElementById('btn-copy-original');
  const btnReplayed = document.getElementById('btn-copy-replayed');

  if (btnOriginal) {
    btnOriginal.addEventListener('click', () => {
      copyToClipboard(wrapper.getAttribute('data-original-yaml') || '', btnOriginal);
    });
  }

  if (btnReplayed) {
    btnReplayed.addEventListener('click', () => {
      copyToClipboard(wrapper.getAttribute('data-replayed-yaml') || '', btnReplayed);
    });
  }

  // -- Column selection ------------------------------------------------------
  const table = wrapper.querySelector('.yaml-diff-table');
  if (!table) return;

  table.addEventListener('mousedown', e => {
    const td = e.target.closest('td.yaml-diff-code');
    if (!td) {
      table.classList.remove('yaml-diff-select-left', 'yaml-diff-select-right');
      return;
    }
    const idx = Array.prototype.indexOf.call(td.parentNode.children, td);
    if (idx === 1) {
      table.classList.add('yaml-diff-select-left');
      table.classList.remove('yaml-diff-select-right');
    } else if (idx === 3) {
      table.classList.add('yaml-diff-select-right');
      table.classList.remove('yaml-diff-select-left');
    }
  });

  document.addEventListener('mouseup', () => {
    setTimeout(() => {
      if (!window.getSelection().toString()) {
        table.classList.remove('yaml-diff-select-left', 'yaml-diff-select-right');
      }
    }, 100);
  });
})();
