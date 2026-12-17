(function() {
  if (window.__FLUX_UI_KIT_LOADED__) return;
  window.__FLUX_UI_KIT_LOADED__ = true;

  var _registry = [];
  var _nextId = 1;

  function escHtml(str) {
    return String(str == null ? '' : str)
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;');
  }

  function registerPrimitive(el, metaFn, actFn) {
    if (!el.__fluxPid) {
      el.__fluxPid = 'p' + (_nextId++);
      _registry.push({ el: el, metaFn: metaFn, actFn: actFn });
    }
    return el.__fluxPid;
  }

  function liveRegistry() {
    _registry = _registry.filter(function(item) {
      return item.el && item.el.isConnected;
    });
    return _registry;
  }

  // ── 1. <flux-ring> : Animated circular SVG gauge ────────────────────────────────────
  class FluxRing extends HTMLElement {
    static get observedAttributes() {
      return ['value', 'max', 'label', 'sublabel', 'size', 'color', 'display'];
    }
    connectedCallback() {
      registerPrimitive(this, function() {
        return {
          id: this.__fluxPid,
          type: 'flux-ring',
          label: this.getAttribute('label') || '',
          value: Number(this.getAttribute('value') || 0),
          max: Number(this.getAttribute('max') || 100)
        };
      }.bind(this), function() { return false; });
      this.render();
    }
    attributeChangedCallback() {
      if (this.isConnected) this.render();
    }
    render() {
      var val = parseFloat(this.getAttribute('value') || '0');
      var max = parseFloat(this.getAttribute('max') || '100');
      if (!isFinite(val)) val = 0;
      if (!isFinite(max) || max <= 0) max = 100;
      var pct = Math.max(0, Math.min(100, (val / max) * 100));
      var size = Math.max(64, Math.min(200, parseInt(this.getAttribute('size') || '108', 10) || 108));
      var color = this.getAttribute('color') || 'var(--accent)';
      var label = this.getAttribute('label') || '';
      var sublabel = this.getAttribute('sublabel') || '';
      var display = this.getAttribute('display') || (Math.round(pct) + '%');

      var stroke = Math.max(7, Math.round(size * 0.085));
      var r = (size - stroke) / 2;
      var c = 2 * Math.PI * r;
      var offset = c - (pct / 100) * c;
      this.setAttribute('data-percent', String(Math.round(pct)));

      this.innerHTML =
        '<div class="fx-ring-wrap">' +
          '<div class="fx-ring-svg-box" style="width:' + size + 'px;height:' + size + 'px;">' +
            '<svg viewBox="0 0 ' + size + ' ' + size + '" width="' + size + '" height="' + size + '">' +
              '<circle cx="' + (size / 2) + '" cy="' + (size / 2) + '" r="' + r + '" fill="none" stroke="rgba(255,255,255,0.09)" stroke-width="' + stroke + '"/>' +
              '<circle cx="' + (size / 2) + '" cy="' + (size / 2) + '" r="' + r + '" fill="none" stroke="' + escHtml(color) + '" stroke-width="' + stroke + '" ' +
                'stroke-linecap="round" stroke-dasharray="' + c.toFixed(2) + '" stroke-dashoffset="' + offset.toFixed(2) + '" ' +
                'transform="rotate(-90 ' + (size / 2) + ' ' + (size / 2) + ')" style="transition:stroke-dashoffset 0.45s cubic-bezier(0.22,1,0.36,1);"/>' +
            '</svg>' +
            '<div class="fx-ring-center">' +
              '<span class="fx-ring-val">' + escHtml(display) + '</span>' +
            '</div>' +
          '</div>' +
          (label || sublabel ? (
            '<div class="fx-ring-meta">' +
              (label ? '<div class="fx-ring-label">' + escHtml(label) + '</div>' : '') +
              (sublabel ? '<div class="fx-ring-sub">' + escHtml(sublabel) + '</div>' : '') +
            '</div>'
          ) : '') +
        '</div>';
    }
  }

  // ── 2. <flux-sparkline> : Luminous SVG trend curve ──────────────────────────────────
  class FluxSparkline extends HTMLElement {
    static get observedAttributes() {
      return ['data', 'height', 'color', 'fill'];
    }
    connectedCallback() {
      registerPrimitive(this, function() {
        return { id: this.__fluxPid, type: 'flux-sparkline', points: this.getAttribute('data') || '' };
      }.bind(this), function() { return false; });
      this.render();
    }
    attributeChangedCallback() {
      if (this.isConnected) this.render();
    }
    render() {
      var raw = (this.getAttribute('data') || '').split(',').map(function(s) {
        return parseFloat(s.trim());
      }).filter(function(n) { return isFinite(n); });
      if (raw.length < 2) raw = [0, 0];
      var h = Math.max(40, Math.min(180, parseInt(this.getAttribute('height') || '68', 10) || 68));
      var w = 320;
      var pad = 8;
      var color = this.getAttribute('color') || 'var(--accent)';
      var fill = this.getAttribute('fill') !== 'false';
      var min = Math.min.apply(null, raw);
      var max = Math.max.apply(null, raw);
      var span = (max - min) || 1;
      var gradId = 'fxSpark_' + (this.__fluxPid || Math.floor(Math.random() * 10000));

      var pts = raw.map(function(v, i) {
        var x = pad + (i / (raw.length - 1)) * (w - pad * 2);
        var y = (h - pad) - ((v - min) / span) * (h - pad * 2);
        return { x: x, y: y };
      });
      var pathD = pts.map(function(p, i) {
        return (i === 0 ? 'M' : 'L') + p.x.toFixed(1) + ',' + p.y.toFixed(1);
      }).join(' ');
      var areaD = pathD + ' L' + pts[pts.length - 1].x.toFixed(1) + ',' + (h - 2) +
        ' L' + pts[0].x.toFixed(1) + ',' + (h - 2) + ' Z';
      var last = pts[pts.length - 1];

      this.setAttribute('data-points', String(raw.length));
      this.innerHTML =
        '<svg viewBox="0 0 ' + w + ' ' + h + '" width="100%" height="' + h + '" preserveAspectRatio="none" style="display:block;overflow:visible;">' +
          '<defs><linearGradient id="' + gradId + '" x1="0" y1="0" x2="0" y2="1">' +
            '<stop offset="0%" stop-color="' + escHtml(color) + '" stop-opacity="0.30"/>' +
            '<stop offset="100%" stop-color="' + escHtml(color) + '" stop-opacity="0.0"/>' +
          '</linearGradient></defs>' +
          (fill ? '<path d="' + areaD + '" fill="url(#' + gradId + ')"/>' : '') +
          '<path d="' + pathD + '" fill="none" stroke="' + escHtml(color) + '" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round"/>' +
          '<circle cx="' + last.x.toFixed(1) + '" cy="' + last.y.toFixed(1) + '" r="4.5" fill="' + escHtml(color) + '" stroke="#0C0E15" stroke-width="2"/>' +
        '</svg>';
    }
  }

  // ── 3. <flux-bar-chart> : Proportional Apple-style breakdown bars ───────────────────
  class FluxBarChart extends HTMLElement {
    static get observedAttributes() {
      return ['items', 'prefix', 'suffix'];
    }
    connectedCallback() {
      registerPrimitive(this, function() {
        return { id: this.__fluxPid, type: 'flux-bar-chart' };
      }.bind(this), function() { return false; });
      this.render();
    }
    attributeChangedCallback() {
      if (this.isConnected) this.render();
    }
    render() {
      var list = [];
      try { list = JSON.parse(this.getAttribute('items') || '[]'); } catch (e) { list = []; }
      if (!Array.isArray(list)) list = [];
      var prefix = this.getAttribute('prefix') || '';
      var suffix = this.getAttribute('suffix') || '';
      var maxVal = list.reduce(function(acc, it) {
        var n = parseFloat(it && it.value != null ? it.value : 0);
        return Math.max(acc, isFinite(n) ? n : 0);
      }, 0) || 1;
      var palette = ['var(--accent)', 'var(--mint)', 'var(--champagne)', 'var(--sky)', 'var(--coral)'];

      var html = '<div class="fx-bars">';
      list.forEach(function(it, idx) {
        var val = parseFloat(it && it.value != null ? it.value : 0);
        if (!isFinite(val)) val = 0;
        var pct = Math.max(2, Math.min(100, (val / maxVal) * 100));
        var col = (it && it.color) ? it.color : palette[idx % palette.length];
        var formatted = (it && it.display != null) ? String(it.display) : (prefix + (Math.round(val * 100) / 100) + suffix);
        html +=
          '<div class="fx-bar-row">' +
            '<div class="fx-bar-head">' +
              '<span class="fx-bar-label">' + escHtml(it && it.label ? it.label : '') + '</span>' +
              '<span class="fx-bar-val">' + escHtml(formatted) + '</span>' +
            '</div>' +
            '<div class="progress-track"><div class="progress-fill" style="width:' + pct.toFixed(1) + '%;background:' + escHtml(col) + ';"></div></div>' +
          '</div>';
      });
      html += '</div>';
      this.innerHTML = html;
    }
  }

  // ── 4. <flux-tabs> / <flux-tab> / <flux-panel> : Segmented tabs primitive ───────────
  class FluxTabs extends HTMLElement {
    static get observedAttributes() { return ['value']; }
    connectedCallback() {
      var self = this;
      this.setAttribute('role', 'tablist');
      registerPrimitive(this, function() {
        var opts = Array.prototype.slice.call(self.querySelectorAll('flux-tab')).map(function(t) {
          return t.getAttribute('value') || t.textContent.trim();
        });
        return { id: self.__fluxPid, type: 'flux-tabs', value: self.value, options: opts };
      }, function(action, payload) {
        var tabs = Array.prototype.slice.call(self.querySelectorAll('flux-tab'));
        if (!tabs.length) return false;
        var nextVal = payload && payload.value ? payload.value : null;
        if (!nextVal) {
          var idx = tabs.findIndex(function(t) { return t.getAttribute('value') === self.value; });
          var nextTab = tabs[(idx + 1) % tabs.length];
          nextVal = nextTab.getAttribute('value') || '';
        }
        self.select(nextVal, true);
        return true;
      });
      setTimeout(function() { self._sync(); }, 0);
    }
    attributeChangedCallback() {
      if (this.isConnected) this._sync();
    }
    get value() {
      var v = this.getAttribute('value');
      if (v) return v;
      var first = this.querySelector('flux-tab');
      return first ? (first.getAttribute('value') || '') : '';
    }
    set value(v) {
      this.setAttribute('value', String(v || ''));
    }
    select(nextVal, emit) {
      if (!nextVal) return;
      this.setAttribute('value', nextVal);
      this._sync();
      if (emit) {
        this.dispatchEvent(new CustomEvent('flux-change', { detail: { value: nextVal }, bubbles: true }));
      }
    }
    _sync() {
      var active = this.value;
      var tabs = this.querySelectorAll('flux-tab');
      tabs.forEach(function(tab) {
        var tv = tab.getAttribute('value') || '';
        var isOn = tv === active;
        tab.setAttribute('role', 'tab');
        tab.setAttribute('tabindex', isOn ? '0' : '-1');
        tab.setAttribute('aria-selected', isOn ? 'true' : 'false');
        tab.setAttribute('data-state', isOn ? 'active' : 'inactive');
      });
      var panels = this.querySelectorAll('flux-panel');
      panels.forEach(function(panel) {
        var pv = panel.getAttribute('value') || '';
        var isOn = pv === active;
        panel.setAttribute('role', 'tabpanel');
        panel.setAttribute('data-state', isOn ? 'open' : 'closed');
        panel.hidden = !isOn;
      });
    }
  }

  class FluxTab extends HTMLElement {
    connectedCallback() {
      var self = this;
      if (!this.__boundClick) {
        this.__boundClick = true;
        this.addEventListener('click', function() {
          var parent = self.closest('flux-tabs');
          if (parent) parent.select(self.getAttribute('value') || '', true);
        });
      }
    }
  }

  class FluxPanel extends HTMLElement {}

  // ── 5. <flux-accordion> / <flux-accordion-item> : Smooth disclosure card ────────────
  class FluxAccordion extends HTMLElement {}

  class FluxAccordionItem extends HTMLElement {
    static get observedAttributes() { return ['open', 'title', 'meta']; }
    connectedCallback() {
      var self = this;
      if (!this.__initialized) {
        this.__initialized = true;
        var initialChildren = Array.prototype.slice.call(this.childNodes);
        var btn = document.createElement('button');
        btn.type = 'button';
        btn.className = 'fx-acc-trigger';
        var body = document.createElement('div');
        body.className = 'fx-acc-body';
        initialChildren.forEach(function(n) { body.appendChild(n); });
        this.innerHTML = '';
        this.appendChild(btn);
        this.appendChild(body);
        this.__trigger = btn;
        this.__body = body;
        btn.addEventListener('click', function() { self.toggle(true); });
      }
      registerPrimitive(this, function() {
        return {
          id: self.__fluxPid,
          type: 'flux-accordion-item',
          label: self.getAttribute('title') || '',
          open: self.hasAttribute('open')
        };
      }, function() {
        self.toggle(true);
        return true;
      });
      this._sync();
    }
    attributeChangedCallback() {
      if (this.isConnected && this.__initialized) this._sync();
    }
    toggle(emit) {
      var nextOpen = !this.hasAttribute('open');
      if (nextOpen) this.setAttribute('open', '');
      else this.removeAttribute('open');
      this._sync();
      if (emit) {
        this.dispatchEvent(new CustomEvent('flux-toggle', { detail: { open: nextOpen, value: this.getAttribute('value') || '' }, bubbles: true }));
      }
    }
    _sync() {
      var isOpen = this.hasAttribute('open');
      this.setAttribute('data-state', isOpen ? 'open' : 'closed');
      var title = this.getAttribute('title') || 'Details';
      var meta = this.getAttribute('meta') || '';
      if (this.__trigger) {
        this.__trigger.setAttribute('aria-expanded', isOpen ? 'true' : 'false');
        this.__trigger.innerHTML =
          '<span class="fx-acc-title">' + escHtml(title) + '</span>' +
          '<span class="fx-acc-right">' +
            (meta ? '<span class="fx-acc-meta">' + escHtml(meta) + '</span>' : '') +
            '<span class="fx-acc-chev" aria-hidden="true">▾</span>' +
          '</span>';
      }
      if (this.__body) {
        this.__body.hidden = !isOpen;
      }
    }
  }

  // ── 6. <flux-chips> / <flux-chip> : Single or multi-select pill group ───────────────
  class FluxChips extends HTMLElement {
    static get observedAttributes() { return ['value']; }
    connectedCallback() {
      var self = this;
      registerPrimitive(this, function() {
        var opts = Array.prototype.slice.call(self.querySelectorAll('flux-chip')).map(function(c) {
          return c.getAttribute('value') || c.textContent.trim();
        });
        return { id: self.__fluxPid, type: 'flux-chips', values: self.values, options: opts };
      }, function(action, payload) {
        var chips = Array.prototype.slice.call(self.querySelectorAll('flux-chip'));
        if (!chips.length) return false;
        var target = (payload && payload.value) ? payload.value : (chips[0].getAttribute('value') || '');
        self.toggleValue(target, true);
        return true;
      });
      setTimeout(function() { self._sync(); }, 0);
    }
    attributeChangedCallback() {
      if (this.isConnected) this._sync();
    }
    get multiple() { return this.hasAttribute('multiple'); }
    get values() {
      return (this.getAttribute('value') || '').split(',').map(function(s) { return s.trim(); }).filter(Boolean);
    }
    toggleValue(val, emit) {
      if (!val) return;
      var next;
      if (this.multiple) {
        var cur = this.values;
        next = cur.indexOf(val) >= 0 ? cur.filter(function(x) { return x !== val; }) : cur.concat([val]);
      } else {
        next = [val];
      }
      this.setAttribute('value', next.join(','));
      this._sync();
      if (emit) {
        this.dispatchEvent(new CustomEvent('flux-change', {
          detail: { value: next[0] || '', values: next },
          bubbles: true
        }));
      }
    }
    _sync() {
      var selected = this.values;
      this.querySelectorAll('flux-chip').forEach(function(chip) {
        var cv = chip.getAttribute('value') || '';
        var isOn = selected.indexOf(cv) >= 0;
        chip.setAttribute('role', 'button');
        chip.setAttribute('tabindex', '0');
        chip.setAttribute('aria-pressed', isOn ? 'true' : 'false');
        chip.setAttribute('data-selected', isOn ? 'true' : 'false');
      });
    }
  }

  class FluxChip extends HTMLElement {
    connectedCallback() {
      var self = this;
      if (!this.__boundClick) {
        this.__boundClick = true;
        this.addEventListener('click', function() {
          var parent = self.closest('flux-chips');
          if (parent) parent.toggleValue(self.getAttribute('value') || '', true);
        });
      }
    }
  }

  // ── 7. <flux-stepper> : Tactile +/- numeric pill control ────────────────────────────
  class FluxStepper extends HTMLElement {
    static get observedAttributes() { return ['value', 'min', 'max', 'step', 'label', 'prefix', 'suffix']; }
    connectedCallback() {
      var self = this;
      registerPrimitive(this, function() {
        return {
          id: self.__fluxPid,
          type: 'flux-stepper',
          label: self.getAttribute('label') || '',
          value: self.value
        };
      }, function(action, payload) {
        var delta = (payload && typeof payload.delta === 'number') ? payload.delta : self.step;
        self.adjust(delta, true);
        return true;
      });
      this.render();
    }
    attributeChangedCallback() {
      if (this.isConnected) this.render();
    }
    get min() { var n = parseFloat(this.getAttribute('min')); return isFinite(n) ? n : 0; }
    get max() { var n = parseFloat(this.getAttribute('max')); return isFinite(n) ? n : 999999; }
    get step() { var n = parseFloat(this.getAttribute('step')); return (isFinite(n) && n > 0) ? n : 1; }
    get value() {
      var n = parseFloat(this.getAttribute('value'));
      return isFinite(n) ? n : this.min;
    }
    set value(v) { this.setAttribute('value', String(v)); }
    adjust(delta, emit) {
      var next = Math.max(this.min, Math.min(this.max, Math.round((this.value + delta) * 1000) / 1000));
      if (next === this.value && delta > 0 && this.value === this.max) return;
      this.setAttribute('value', String(next));
      this.render();
      if (emit) {
        this.dispatchEvent(new CustomEvent('flux-change', { detail: { value: next }, bubbles: true }));
      }
    }
    render() {
      var self = this;
      var val = this.value;
      var label = this.getAttribute('label') || '';
      var prefix = this.getAttribute('prefix') || '';
      var suffix = this.getAttribute('suffix') || '';
      var atMin = val <= this.min;
      var atMax = val >= this.max;
      this.setAttribute('data-at-min', atMin ? 'true' : 'false');
      this.setAttribute('data-at-max', atMax ? 'true' : 'false');
      this.innerHTML =
        '<div class="fx-stepper-row">' +
          (label ? '<span class="fx-stepper-label">' + escHtml(label) + '</span>' : '') +
          '<div class="fx-stepper-pill">' +
            '<button type="button" class="fx-step-btn fx-step-dec" aria-label="Decrease"' + (atMin ? ' disabled' : '') + '>−</button>' +
            '<span class="fx-step-val">' + escHtml(prefix + val + suffix) + '</span>' +
            '<button type="button" class="fx-step-btn fx-step-inc" aria-label="Increase"' + (atMax ? ' disabled' : '') + '>+</button>' +
          '</div>' +
        '</div>';
      var dec = this.querySelector('.fx-step-dec');
      var inc = this.querySelector('.fx-step-inc');
      if (dec) dec.onclick = function() { self.adjust(-self.step, true); };
      if (inc) inc.onclick = function() { self.adjust(self.step, true); };
    }
  }

  // ── 8. <flux-slider> : Labeled sculpted range slider with live readout ──────────────
  class FluxSlider extends HTMLElement {
    static get observedAttributes() { return ['value', 'min', 'max', 'step', 'label', 'prefix', 'suffix']; }
    connectedCallback() {
      var self = this;
      registerPrimitive(this, function() {
        return {
          id: self.__fluxPid,
          type: 'flux-slider',
          label: self.getAttribute('label') || '',
          value: self.value,
          min: self.min,
          max: self.max
        };
      }, function(action, payload) {
        var next = (payload && typeof payload.value === 'number')
          ? payload.value
          : Math.min(self.max, self.value + self.step);
        self.setValue(next, true);
        return true;
      });
      this.render();
    }
    attributeChangedCallback() {
      if (this.isConnected) this._updateVisual();
    }
    get min() { var n = parseFloat(this.getAttribute('min')); return isFinite(n) ? n : 0; }
    get max() { var n = parseFloat(this.getAttribute('max')); return isFinite(n) ? n : 100; }
    get step() { var n = parseFloat(this.getAttribute('step')); return (isFinite(n) && n > 0) ? n : 1; }
    get value() { var n = parseFloat(this.getAttribute('value')); return isFinite(n) ? n : this.min; }
    set value(v) { this.setAttribute('value', String(v)); }
    setValue(next, emit) {
      var clamped = Math.max(this.min, Math.min(this.max, next));
      this.setAttribute('value', String(clamped));
      this._updateVisual();
      if (emit) {
        this.dispatchEvent(new CustomEvent('flux-change', { detail: { value: clamped }, bubbles: true }));
      }
    }
    render() {
      var self = this;
      this.innerHTML =
        '<div class="fx-slider-wrap">' +
          '<div class="fx-slider-head">' +
            '<span class="fx-slider-label"></span>' +
            '<span class="fx-slider-readout"></span>' +
          '</div>' +
          '<input type="range" class="fx-slider-input" />' +
        '</div>';
      var inp = this.querySelector('.fx-slider-input');
      if (inp) {
        inp.addEventListener('input', function() {
          self.setValue(parseFloat(inp.value), true);
        });
      }
      this._updateVisual();
    }
    _updateVisual() {
      var inp = this.querySelector('.fx-slider-input');
      var lbl = this.querySelector('.fx-slider-label');
      var ro = this.querySelector('.fx-slider-readout');
      if (!inp) return;
      var val = this.value;
      var min = this.min;
      var max = this.max;
      var pct = max > min ? ((val - min) / (max - min)) * 100 : 0;
      inp.min = String(min);
      inp.max = String(max);
      inp.step = String(this.step);
      if (parseFloat(inp.value) !== val) inp.value = String(val);
      inp.style.background = 'linear-gradient(90deg, var(--accent) ' + pct.toFixed(1) + '%, rgba(255,255,255,0.12) ' + pct.toFixed(1) + '%)';
      if (lbl) lbl.textContent = this.getAttribute('label') || '';
      if (ro) ro.textContent = (this.getAttribute('prefix') || '') + val + (this.getAttribute('suffix') || '');
    }
  }

  // ── 9. <flux-switch> : Authentic tactile iOS-style toggle switch ────────────────────
  class FluxSwitch extends HTMLElement {
    static get observedAttributes() { return ['checked', 'label', 'hint']; }
    connectedCallback() {
      var self = this;
      registerPrimitive(this, function() {
        return {
          id: self.__fluxPid,
          type: 'flux-switch',
          label: self.getAttribute('label') || '',
          checked: self.checked
        };
      }, function() {
        self.toggle(true);
        return true;
      });
      this.render();
    }
    attributeChangedCallback() {
      if (this.isConnected) this.render();
    }
    get checked() { return this.hasAttribute('checked'); }
    set checked(v) {
      if (v) this.setAttribute('checked', '');
      else this.removeAttribute('checked');
    }
    toggle(emit) {
      var next = !this.checked;
      this.checked = next;
      this.render();
      if (emit) {
        this.dispatchEvent(new CustomEvent('flux-change', { detail: { checked: next }, bubbles: true }));
      }
    }
    render() {
      var self = this;
      var on = this.checked;
      var label = this.getAttribute('label') || '';
      var hint = this.getAttribute('hint') || '';
      this.setAttribute('data-state', on ? 'checked' : 'unchecked');
      this.innerHTML =
        '<button type="button" class="fx-switch-row" role="switch" aria-checked="' + (on ? 'true' : 'false') + '" data-state="' + (on ? 'checked' : 'unchecked') + '">' +
          '<span class="fx-switch-copy">' +
            (label ? '<span class="fx-switch-label">' + escHtml(label) + '</span>' : '') +
            (hint ? '<span class="fx-switch-hint">' + escHtml(hint) + '</span>' : '') +
          '</span>' +
          '<span class="fx-switch-track"><span class="fx-switch-thumb"></span></span>' +
        '</button>';
      var btn = this.querySelector('.fx-switch-row');
      if (btn) btn.onclick = function() { self.toggle(true); };
    }
  }

  // Register custom elements safely
  var defs = [
    ['flux-ring', FluxRing],
    ['flux-sparkline', FluxSparkline],
    ['flux-bar-chart', FluxBarChart],
    ['flux-tabs', FluxTabs],
    ['flux-tab', FluxTab],
    ['flux-panel', FluxPanel],
    ['flux-accordion', FluxAccordion],
    ['flux-accordion-item', FluxAccordionItem],
    ['flux-chips', FluxChips],
    ['flux-chip', FluxChip],
    ['flux-stepper', FluxStepper],
    ['flux-slider', FluxSlider],
    ['flux-switch', FluxSwitch]
  ];
  defs.forEach(function(pair) {
    if (!customElements.get(pair[0])) {
      customElements.define(pair[0], pair[1]);
    }
  });

  // ── Agent Bridge (snapshot / act) inspired by ui-sdk.dev ────────────────────────────
  window.FluxAgent = Object.freeze({
    snapshot: function() {
      return {
        primitives: liveRegistry().map(function(item) {
          try { return item.metaFn(); } catch (e) { return { id: item.el.__fluxPid, error: String(e) }; }
        })
      };
    },
    act: function(primitiveId, action, payload) {
      var found = liveRegistry().find(function(item) { return item.el.__fluxPid === primitiveId; });
      if (!found) return false;
      return Boolean(found.actFn(action || 'default', payload || null));
    }
  });
})();
