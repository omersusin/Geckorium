(function () {
  'use strict';

  var appRoot = document.getElementById('app');
  if (!appRoot) return;

  var config = null;
  var currentLang = readStored('support_lang');
  if (currentLang !== 'en' && currentLang !== 'tr') {
    var navLang = (navigator.languages && navigator.languages[0]) || navigator.language || 'en';
    currentLang = String(navLang).toLowerCase().indexOf('tr') === 0 ? 'tr' : 'en';
  }
  var storedTheme = readStored('support_theme');
  var currentTheme = storedTheme === 'light' || storedTheme === 'dark' ? storedTheme : 'auto';
  var currentProject = null;
  var pendingFocusId = null;

  var query = new URLSearchParams(window.location.search);
  var requestedContext = String(query.get('project') || query.get('from') || '')
    .trim()
    .toLowerCase();

  function readStored(key) {
    try {
      return window.localStorage.getItem(key);
    } catch (_) {
      return null;
    }
  }

  function writeStored(key, value) {
    try {
      window.localStorage.setItem(key, value);
    } catch (_) {
      // Storage can be unavailable in private context; page still works.
    }
  }

  function applyTheme() {
    if (currentTheme === 'auto') {
      document.documentElement.removeAttribute('data-theme');
    } else {
      document.documentElement.setAttribute('data-theme', currentTheme);
    }
  }

  function applyDocumentLanguage() {
    document.documentElement.lang = currentLang;
  }

  function pick(value) {
    if (value && typeof value === 'object' && !Array.isArray(value)) {
      var chosen = value[currentLang];
      if (typeof chosen === 'string' && chosen.trim()) return chosen;
      if (typeof value.en === 'string') return value.en;
      if (typeof value.tr === 'string') return value.tr;
      return '';
    }
    return typeof value === 'string' ? value : '';
  }

  function t(key, vars) {
    var entry = config && config.ui ? config.ui[key] : '';
    var text = pick(entry) || key;
    if (vars) {
      Object.keys(vars).forEach(function (name) {
        text = text.split('{' + name + '}').join(String(vars[name]));
      });
    }
    return text;
  }

  function el(tag, className, text) {
    var node = document.createElement(tag);
    if (className) node.className = className;
    if (text !== undefined && text !== null) node.textContent = String(text);
    return node;
  }

  function safeHttpsUrl(value) {
    if (typeof value !== 'string') return null;
    try {
      var url = new URL(value.trim());
      return url.protocol === 'https:' ? url.href : null;
    } catch (_) {
      return null;
    }
  }

  function externalAnchor(label, url, className) {
    var href = safeHttpsUrl(url);
    var anchor = el('a', className || 'text-link', label);
    if (!href) {
      anchor.setAttribute('aria-disabled', 'true');
      return anchor;
    }
    anchor.href = href;
    anchor.target = '_blank';
    anchor.rel = 'noopener noreferrer';
    anchor.appendChild(el('span', 'sr-only', ' (' + t('opensNew') + ')'));
    return anchor;
  }

  function externalRow(label, meta, url) {
    var item = el('li');
    var href = safeHttpsUrl(url);
    var link = el('a', 'link-row');
    var textWrap = el('span');
    textWrap.appendChild(el('span', 'link-label', label));
    if (meta) {
      textWrap.appendChild(el('span', 'link-handle', ' ' + meta));
    }
    link.appendChild(textWrap);
    if (!href) {
      link.setAttribute('aria-disabled', 'true');
      item.appendChild(link);
      return item;
    }
    link.href = href;
    link.target = '_blank';
    link.rel = 'noopener noreferrer';
    link.appendChild(el('span', 'sr-only', '(' + t('opensNew') + ')'));
    item.appendChild(link);
    return item;
  }

  function resolveProject(cfg, requested) {
    if (!requested || !cfg.projects || typeof cfg.projects !== 'object') return null;
    var keys = Object.keys(cfg.projects);
    for (var i = 0; i < keys.length; i++) {
      if (keys[i].toLowerCase() === requested) {
        var data = cfg.projects[keys[i]];
        if (data && typeof data === 'object') {
          return { id: keys[i], data: data };
        }
      }
    }
    return null;
  }

  function validateConfig(data) {
    if (!data || typeof data !== 'object') throw new Error('invalid config');
    if (!data.site || !data.developer || !data.general || !data.ui) {
      throw new Error('missing config sections');
    }
    if (!Array.isArray(data.payments) || !Array.isArray(data.crypto) ||
        !Array.isArray(data.developerSocials) || typeof data.projects !== 'object') {
      throw new Error('invalid config collections');
    }
  }

  function themeLabel() {
    var key = currentTheme === 'light' ? 'themeLight' :
      (currentTheme === 'dark' ? 'themeDark' : 'themeAuto');
    return t(key);
  }

  async function copyText(text) {
    if (navigator.clipboard && window.isSecureContext) {
      await navigator.clipboard.writeText(text);
      return;
    }
    var area = document.createElement('textarea');
    area.value = text;
    area.setAttribute('readonly', '');
    area.className = 'clipboard-proxy';
    document.body.appendChild(area);
    area.select();
    var ok = false;
    try {
      ok = document.execCommand('copy');
    } finally {
      document.body.removeChild(area);
    }
    if (!ok) throw new Error('copy failed');
  }

  function drawQr(canvas, address, entry) {
    if (typeof window.qrcode !== 'function') {
      throw new Error('qr library unavailable');
    }
    var qr = window.qrcode(0, 'M');
    qr.addData(address);
    qr.make();
    var modules = qr.getModuleCount();
    var quiet = 4;
    var total = modules + quiet * 2;
    var cell = Math.max(4, Math.floor(200 / total));
    var size = total * cell;
    canvas.width = size;
    canvas.height = size;
    var ctx = canvas.getContext('2d');
    if (!ctx) throw new Error('canvas unavailable');
    ctx.fillStyle = '#FFFFFF';
    ctx.fillRect(0, 0, size, size);
    ctx.fillStyle = '#000000';
    for (var row = 0; row < modules; row++) {
      for (var col = 0; col < modules; col++) {
        if (qr.isDark(row, col)) {
          ctx.fillRect((col + quiet) * cell, (row + quiet) * cell, cell, cell);
        }
      }
    }
    canvas.setAttribute('role', 'img');
    canvas.setAttribute(
      'aria-label',
      t('qrAria', { name: entry.name || entry.symbol || 'crypto', network: entry.network || '' })
    );
  }

  function buildPaymentList() {
    var list = el('ul', 'support-list');
    config.payments.forEach(function (payment) {
      if (!payment || typeof payment !== 'object') return;
      var href = safeHttpsUrl(payment.url);
      if (!href) return;
      var item = el('li');
      var link = el('a', 'support-link');
      link.href = href;
      link.target = '_blank';
      link.rel = 'noopener noreferrer';
      var body = el('span');
      body.appendChild(el('span', 'support-name', pick(payment.title) || payment.title || ''));
      body.appendChild(el('span', 'support-desc', pick(payment.description)));
      link.appendChild(body);
      var action = el('span', 'support-action', pick(payment.action) || '');
      action.appendChild(el('span', 'sr-only', ' (' + t('opensNew') + ')'));
      link.appendChild(action);
      item.appendChild(link);
      list.appendChild(item);
    });
    return list;
  }

  function buildCryptoEntry(entry) {
    var article = el('article', 'crypto-entry');
    var head = el('div', 'crypto-head');
    head.appendChild(el('span', 'badge', entry.badge || (entry.symbol + ' · ' + entry.network)));
    head.appendChild(el('h3', 'crypto-name', entry.name || entry.symbol || ''));
    var type = el('p', 'crypto-type', pick(entry.addressType));
    head.appendChild(type);
    article.appendChild(head);

    if (Array.isArray(entry.networks) && entry.networks.length) {
      var networks = el('p', 'networks');
      networks.appendChild(el('strong', '', t('networksLabel') + ': '));
      networks.appendChild(document.createTextNode(entry.networks.join(', ')));
      article.appendChild(networks);
    }

    var warning = el('p', 'warning');
    warning.appendChild(el('strong', '', t('wrongChain')));
    warning.appendChild(document.createTextNode(pick(entry.warning)));
    article.appendChild(warning);

    var address = String(entry.address || '');
    var addressBox = el('div', 'address-box');
    addressBox.appendChild(el('span', 'address-label', t('addressLabel')));
    var code = el('code', 'address-code', address);
    addressBox.appendChild(code);
    article.appendChild(addressBox);

    var actions = el('div', 'crypto-actions');
    var copyButton = el('button', 'button small', t('copy'));
    copyButton.type = 'button';
    var qrButton = el('button', 'button small', t('showQr'));
    qrButton.type = 'button';
    qrButton.setAttribute('aria-expanded', 'false');
    actions.appendChild(copyButton);
    actions.appendChild(qrButton);
    article.appendChild(actions);

    var status = el('p', 'status');
    status.setAttribute('role', 'status');
    status.setAttribute('aria-live', 'polite');
    article.appendChild(status);

    var qrPanel = el('div', 'qr-panel');
    qrPanel.hidden = true;
    var canvas = document.createElement('canvas');
    canvas.className = 'qr-canvas';
    qrPanel.appendChild(canvas);
    article.appendChild(qrPanel);

    copyButton.addEventListener('click', function () {
      copyText(address).then(function () {
        status.textContent = t('copied');
        copyButton.textContent = t('copied');
        window.setTimeout(function () {
          if (copyButton.isConnected) copyButton.textContent = t('copy');
        }, 2200);
      }).catch(function () {
        status.textContent = t('copyFailed');
      });
    });

    qrButton.addEventListener('click', function () {
      var open = qrPanel.hidden;
      if (open) {
        try {
          drawQr(canvas, address, entry);
        } catch (_) {
          status.textContent = t('error');
          return;
        }
      }
      qrPanel.hidden = !open;
      qrButton.textContent = t(open ? 'hideQr' : 'showQr');
      qrButton.setAttribute('aria-expanded', open ? 'true' : 'false');
    });

    return article;
  }

  function buildSupportColumn() {
    var column = el('div', 'primary-column');
    var support = el('section', 'section-block');
    support.setAttribute('aria-labelledby', 'support-heading');
    var heading = el('h2', 'section-title large', t('supportHeading'));
    heading.id = 'support-heading';
    support.appendChild(heading);
    support.appendChild(el('p', 'section-lede', t('supportLead')));

    if (config.payments.length) {
      support.appendChild(el('h3', 'sub-heading', t('paymentsHeading')));
      support.appendChild(buildPaymentList());
    }

    if (config.crypto.length) {
      var cryptoSection = el('div');
      cryptoSection.appendChild(el('h3', 'sub-heading', t('cryptoHeading')));
      cryptoSection.appendChild(el('p', 'section-lede', t('cryptoLead')));
      var cryptoList = el('div', 'crypto-list');
      config.crypto.forEach(function (entry) {
        if (entry && typeof entry === 'object' && typeof entry.address === 'string') {
          cryptoList.appendChild(buildCryptoEntry(entry));
        }
      });
      cryptoSection.appendChild(cryptoList);
      support.appendChild(cryptoSection);
    }

    column.appendChild(support);
    return column;
  }

  function buildCommunitySection() {
    var section = el('section', 'side-section');
    section.appendChild(el('h2', 'side-title', t('communityHeading')));
    var card = el('div', 'context-card');
    if (currentProject) {
      var project = currentProject.data;
      card.appendChild(el('h3', 'context-name', project.name || currentProject.id));
      if (project.tagline) {
        card.appendChild(el('p', 'side-text', pick(project.tagline)));
      }
      var links = el('ul', 'link-list');
      if (project.repo) links.appendChild(externalRow(t('repo'), '', project.repo));
      if (project.issues) links.appendChild(externalRow(t('issues'), '', project.issues));
      if (project.channel && project.channel.url) {
        links.appendChild(externalRow(pick(project.channel.label) || t('communityHeading'), '', project.channel.url));
      }
      if (project.group && project.group.url) {
        links.appendChild(externalRow(pick(project.group.label) || t('communityHeading'), '', project.group.url));
      }
      card.appendChild(links);
      section.appendChild(card);
      var back = el('p', 'side-action');
      var backLink = el('a', 'text-link', t('backToGeneral'));
      backLink.href = './';
      back.appendChild(backLink);
      section.appendChild(back);
    } else {
      var intro = el('p', 'side-text', pick(config.general.description));
      section.appendChild(intro);
      var index = el('div', 'project-index');
      Object.keys(config.projects || {}).forEach(function (key) {
        var projectData = config.projects[key] || {};
        var row = el('div', 'project-row');
        row.appendChild(el('h3', 'project-row-name', projectData.name || key));
        if (projectData.tagline) row.appendChild(el('p', '', pick(projectData.tagline)));
        var contextLink = el('a', 'text-link', t('supporting', { project: projectData.name || key }));
        contextLink.href = '?from=' + encodeURIComponent(key.toLowerCase());
        row.appendChild(contextLink);
        if (projectData.repo) {
          row.appendChild(document.createTextNode(' · '));
          row.appendChild(externalAnchor(t('repo'), projectData.repo, 'text-link'));
        }
        index.appendChild(row);
      });
      section.appendChild(index);
    }
    section.appendChild(el('p', 'routing-note', t('routingNote')));
    return section;
  }

  function buildDeveloperSection() {
    var section = el('section', 'side-section');
    section.appendChild(el('h2', 'side-title', t('developerHeading')));
    section.appendChild(el('p', 'developer-name', config.developer.name || ''));
    if (config.developer.handle) {
      section.appendChild(el('p', 'developer-handle', '@' + config.developer.handle));
    }
    if (config.developer.bio) {
      section.appendChild(el('p', 'side-text', pick(config.developer.bio)));
    }
    var label = el('p', 'side-text');
    label.appendChild(el('strong', '', t('developerSocials')));
    section.appendChild(label);
    var list = el('ul', 'link-list');
    config.developerSocials.forEach(function (social) {
      if (!social || !social.url) return;
      list.appendChild(externalRow(social.label || '', social.handle || '', social.url));
    });
    section.appendChild(list);
    section.appendChild(el('p', 'privacy-note', t('privacy')));
    return section;
  }

  function buildFooter() {
    var footer = el('footer', 'site-footer');
    var meta = el('div', 'footer-meta');
    meta.appendChild(el('span', '', '© ' + (config.developer.name || '') + ', 2026'));
    var license = el('a', 'text-link', t('license'));
    license.href = 'LICENSE';
    license.target = '_blank';
    license.rel = 'noopener noreferrer';
    license.appendChild(el('span', 'sr-only', ' (' + t('opensNew') + ')'));
    meta.appendChild(license);
    footer.appendChild(meta);
    footer.appendChild(el('span', '', pick(config.site.name) || 'omersusin / support'));
    return footer;
  }

  function render() {
    if (!config) return;
    applyDocumentLanguage();
    var title = pick(config.site.title) || 'Support';
    document.title = title + ' · ' + (pick(config.site.name) || 'omersusin');
    var metaDesc = document.querySelector('meta[name="description"]');
    if (metaDesc) metaDesc.setAttribute('content', pick(config.site.description));

    var fragment = document.createDocumentFragment();
    var skip = el('a', 'skip-link', t('skip'));
    skip.href = '#main';
    fragment.appendChild(skip);

    var page = el('div', 'page');
    var header = el('header', 'site-header');
    var brand = el('a', 'brand');
    brand.href = './';
    var mark = el('span', 'brand-mark', 'G');
    mark.setAttribute('aria-hidden', 'true');
    brand.appendChild(mark);
    var brandCopy = el('span', 'brand-copy');
    brandCopy.appendChild(el('span', 'brand-name', pick(config.site.name) || 'omersusin / support'));
    brandCopy.appendChild(el('span', 'brand-tag', t('headerTag')));
    brand.appendChild(brandCopy);
    header.appendChild(brand);

    var controls = el('div', 'controls');
    var langButton = el('button', 'button small', pick(config.ui.languageToggle));
    langButton.type = 'button';
    langButton.id = 'langToggle';
    langButton.setAttribute('aria-label', pick(config.ui.languageToggleAria));
    langButton.addEventListener('click', function () {
      currentLang = currentLang === 'en' ? 'tr' : 'en';
      writeStored('support_lang', currentLang);
      pendingFocusId = 'langToggle';
      render();
    });
    var themeButton = el('button', 'button small', themeLabel());
    themeButton.type = 'button';
    themeButton.id = 'themeToggle';
    themeButton.setAttribute(
      'aria-label',
      t('themeToggleAria', { theme: themeLabel() })
    );
    themeButton.addEventListener('click', function () {
      currentTheme = currentTheme === 'auto' ? 'light' : (currentTheme === 'light' ? 'dark' : 'auto');
      writeStored('support_theme', currentTheme);
      applyTheme();
      pendingFocusId = 'themeToggle';
      render();
    });
    controls.appendChild(langButton);
    controls.appendChild(themeButton);
    header.appendChild(controls);
    page.appendChild(header);

    var hero = el('section', 'hero');
    var tag = el('p', 'context-tag');
    tag.appendChild(el('span', 'tag-dot'));
    tag.appendChild(document.createTextNode(
      currentProject ? t('supporting', { project: currentProject.data.name || currentProject.id }) : t('generalLabel')
    ));
    hero.appendChild(tag);
    var h1 = el('h1', '', pick(config.site.title) || '');
    hero.appendChild(h1);
    var ledeText = currentProject
      ? pick(currentProject.data.tagline)
      : pick(config.general.description);
    hero.appendChild(el('p', 'hero-lede', ledeText));
    if (currentProject && currentProject.data.description) {
      hero.appendChild(el('p', 'hero-project', pick(currentProject.data.description)));
    }
    page.appendChild(hero);

    var main = el('main');
    main.id = 'main';
    var grid = el('div', 'content-grid');
    grid.appendChild(buildSupportColumn());
    var side = el('aside', 'side');
    side.setAttribute('aria-label', t('communityHeading') + ' and ' + t('developerHeading'));
    side.appendChild(buildCommunitySection());
    side.appendChild(buildDeveloperSection());
    grid.appendChild(side);
    main.appendChild(grid);
    page.appendChild(main);
    page.appendChild(buildFooter());
    fragment.appendChild(page);
    appRoot.replaceChildren(fragment);

    if (pendingFocusId) {
      var target = document.getElementById(pendingFocusId);
      pendingFocusId = null;
      if (target) target.focus();
    }
  }

  function renderError() {
    var message = currentLang === 'tr'
      ? 'Destek seçenekleri yüklenemedi. Sayfayı yenileyin veya yapılandırma dosyasını doğrudan açın.'
      : 'Could not load support options. Refresh the page or open the configuration file directly.';
    var title = currentLang === 'tr' ? 'Destek sayfası kullanılamıyor' : 'Support page unavailable';
    var retry = currentLang === 'tr' ? 'Yeniden dene' : 'Retry';
    var page = el('div', 'page');
    var box = el('div', 'error-box');
    box.setAttribute('role', 'alert');
    box.appendChild(el('h1', '', title));
    box.appendChild(el('p', '', message));
    var button = el('button', 'button primary', retry);
    button.type = 'button';
    button.addEventListener('click', function () {
      window.location.reload();
    });
    box.appendChild(button);
    page.appendChild(box);
    appRoot.replaceChildren(page);
  }

  async function load() {
    try {
      var response = await fetch('config.json', { cache: 'no-store', credentials: 'omit' });
      if (!response.ok) throw new Error('config request failed');
      var data = await response.json();
      validateConfig(data);
      config = data;
      if (!Array.isArray(config.site.languages) || config.site.languages.indexOf(currentLang) === -1) {
        currentLang = config.site.defaultLanguage === 'tr' ? 'tr' : 'en';
      }
      currentProject = resolveProject(config, requestedContext);
      applyTheme();
      applyDocumentLanguage();
      render();
    } catch (_) {
      renderError();
    }
  }

  applyTheme();
  applyDocumentLanguage();
  load();
})();
