// Injected at document start on the program's exact origins. Reads only the text of the configured
// balance element, whether a password or other entry field is visible, and the short labels of sign-in
// controls; never form values, cookies, or storage. Types the user's saved sign-in or a texted code only
// when the app sends a fill or code command for this page, and presses a "Sign in" control only when the app
// allows its own sign-in.
(function () {
  'use strict';
  var bridge = window.MileStoneBridge;
  if (!bridge || window.top !== window || window.__mileStoneArmed) return;
  window.__mileStoneArmed = true;

  var STABLE_MS = 1500;
  // Balance widgets often show 0 until the account loads (Aeroplan), so a zero must hold much longer to count.
  var ZERO_STABLE_MS = 8000;
  var LOGIN_SCAN_MS = 500;
  var FRAME_SCAN_MS = 1000;
  var REFUSAL_MS = 4000;
  // Pages built by a framework can replace their sign-in form after it first appears (Capital One); a form typed
  // into before that is discarded, so MileStone waits for the form to settle before filling it.
  var LOGIN_SETTLE_MS = 1500;
  // A submitted form can stay on screen while the site checks it (Amex leaves after about 5 s), so a form that never
  // leaves counts as refused only after this long.
  var SAME_PAGE_REFUSAL_MS = 15000;
  // A page still loading its own scripts can ignore a typed form and its button (Capital One while other programs
  // refresh), so the first fill waits for the page to finish loading, up to this long.
  var PAGE_READY_CAP_MS = 10000;
  var MAX_TEXT = 200;
  var PLACEHOLDER = /^(-+|n\/a|loading\W*|\.{3}|\u2026)$/i;
  var run = null;

  function post(message) {
    bridge.postMessage(JSON.stringify(message));
  }

  function isVisible(el) {
    if (!el.getClientRects().length) return false;
    var view = el.ownerDocument.defaultView || window;
    var style = view.getComputedStyle(el);
    return style.visibility !== 'hidden' && style.display !== 'none';
  }

  // Matches in the document, every open shadow root, and every same-origin frame, where component-based sites
  // and framed sign-in boxes (Chase) put their fields. Cross-origin frames are unreadable and skipped.
  function deepQuery(selector) {
    var found = [];
    (function visit(root) {
      found.push.apply(found, root.querySelectorAll(selector));
      var all = root.querySelectorAll('*');
      for (var i = 0; i < all.length; i++) {
        if (all[i].shadowRoot) visit(all[i].shadowRoot);
        if (all[i].tagName === 'IFRAME') {
          var frameDoc = null;
          try { frameDoc = all[i].contentDocument; } catch (e) { frameDoc = null; }
          if (frameDoc) visit(frameDoc);
        }
      }
    })(document);
    return found;
  }

  function anyVisible(fields) {
    for (var i = 0; i < fields.length; i++) if (!fields[i].disabled && isVisible(fields[i])) return true;
    return false;
  }

  var PASSWORD_FIELDS = '[type="password"]';
  // Includes custom input components whose inner field may sit in a closed shadow root.
  var ENTRY_FIELDS = 'input:not([type]), input[type="text"], input[type="tel"], input[type="number"], input[type="email"], ' +
    PASSWORD_FIELDS + ', [autocomplete="one-time-code"], mds-text-input, mds-password-input';

  // Password boxes, leaving out masked one-time-code boxes.
  function passwordFields() {
    return deepQuery(PASSWORD_FIELDS).filter(function (el) {
      return !el.disabled && isVisible(el) && !isCodeField(el);
    });
  }

  function hasVisiblePasswordField() {
    return passwordFields().length > 0;
  }

  // A visible field the user could be typing into, such as a one-time code.
  function hasVisibleEntryField() {
    return anyVisible(deepQuery(ENTRY_FIELDS));
  }

  var TEXT_INPUTS = 'input:not([type]), input[type=""], input[type="text"], input[type="search"], input[type="tel"], input[type="number"], input[type="email"]';
  // HTML gives blank or unknown type attributes native text behavior; selectors alone omit those fields.
  function textFields() {
    return deepQuery('input').filter(function (el) { return /^(text|search|tel|number|email)$/.test(el.type); });
  }
  var CODE_HINT = /(otp|one.?time|passcode|verification|security.?code|auth.?code|^code$|[-_ ]code$|^code[-_ ])/i;
  var NOT_CODE = /(zip|postal|promo|country|area|card|account|user|email|phone)/i;
  // A label may say where the code went ("sent to your phone"), so only other kinds of code rule it out.
  var LABEL_CODE = /(otp|one.?time|passcode|verification|security code|\bcode\b)/i;
  var NOT_CODE_LABEL = /(zip|postal|promo|coupon|discount|country|area code|card|confirmation code|booking|record locator)/i;
  var REMEMBER = /(remember|trust|keep me signed|save (this )?(device|browser)|don.t (ask|require)\b.* again|recognize)/i;
  var SUBMIT = /^(sign in( with password)?|sign on|log in|log on|login|continue|next|submit|verify|confirm|done)$/i;
  var REVEAL = /^(show|hide|reveal|view)( (the |your )?password)?$|^toggle .*password/i;
  var CHOOSE_TEXT = /\b(text( message)?|sms)\b/i;
  var EMAIL_SETUP = /\b(set[ -]?up|add|register|configure)\b.*\be-?mail\b/i;
  var SAVE_DEVICE = /^(yes,? )?(save|trust|remember)( this)? (device|browser|computer)$/i;
  // A save-device prompt MileStone cannot answer with a plain save (Amex wants a device name first) is declined, as the
  // owner does by hand (2026-12-18); only on a page whose text offers to save, remember or trust this device.
  var NOT_NOW = /^(not now|skip( for now)?|maybe later|remind me later|no,? thanks|not this time|don.t save|do not save)$/i;
  var DEVICE_PROMPT = /\b(save|remember|trust|recogni[sz]e)\b[^.?!]{0,40}\b(device|browser|computer)\b/i;
  // An account-type choice after sign-in (Delta); the personal account is the one MileStone reads.
  var PERSONAL = /^personal\b/i;
  var BUSINESS = /^business\b/i;
  // A page with no sign-in form whose sign-in opens from a control (Aeroplan's header); pressed once per page, and
  // only after OPEN_SIGN_IN_MS so a still-valid session can show its balance first.
  var OPEN_SIGN_IN = /^(sign in|log in|login|sign in ?(\/|or) ?join|log in ?(\/|or) ?join)$/i;
  var OPEN_SIGN_IN_MS = 3000;
  // A balance shown only in a panel (Marriott's account drawer) is revealed by pressing the catalog's control once.
  var REVEAL_MS = 2500;
  // A sign-in that offers an emailed link first and a password on request (Hyatt); pressed once per page.
  var PASSWORD_ROUTE = /^((sign|log) ?in (with|using) (a |your )?password|use (a |your )?password( instead)?|enter (a |your )?password( instead)?)$/i;
  var LAST_NAME = /(last.?name|surname|family.?name|lname)/i;
  // The first step of a sign-in that asks for the username alone and the password on a later page (Hyatt).
  var IDENTITY = /(user|e-?mail|login|member|account.?(id|number)|sign.?in.?id)/i;

  function visibleOnly(list) {
    return list.filter(function (el) { return !el.disabled && isVisible(el); });
  }

  function attr(el, name) {
    return (el.getAttribute && el.getAttribute(name)) || '';
  }

  // The short label of a control; long text is never a control label and is not read further.
  function label(el) {
    var text = attr(el, 'aria-label') || (el.labels && el.labels[0] && el.labels[0].textContent) ||
      (el.closest && el.closest('label') && el.closest('label').textContent) || el.textContent || attr(el, 'value');
    text = (text || '').replace(/\s+/g, ' ').trim();
    return text.length <= 60 ? text : '';
  }

  // The visible label tied to a field (United names its code box only there); short text only.
  function fieldLabel(el) {
    var parts = [];
    if (el.labels) for (var i = 0; i < el.labels.length; i++) parts.push(el.labels[i].textContent || '');
    attr(el, 'aria-labelledby').split(/\s+/).forEach(function (id) {
      var named = id && el.ownerDocument.getElementById(id);
      if (named) parts.push(named.textContent || '');
    });
    var text = parts.join(' ').replace(/\s+/g, ' ').trim();
    return text.length <= 120 ? text : '';
  }

  function isCodeField(el) {
    if (attr(el, 'autocomplete') === 'one-time-code') return true;
    var hint = [attr(el, 'name'), el.id, attr(el, 'aria-label'), attr(el, 'placeholder'), attr(el, 'data-testid')].join(' ');
    if (NOT_CODE.test(hint)) return false;
    if (CODE_HINT.test(hint)) return true;
    var text = fieldLabel(el);
    return LABEL_CODE.test(text) && !NOT_CODE_LABEL.test(text);
  }

  // A sign-in error the site shows on screen, by its accessible markers. A screen-reader-only announcer (a 1 px live
  // region, as Angular pages such as Capital One keep) is never on screen and is left out. Message text is only
  // compared inside the page, against what the same marker showed before MileStone typed; it is never sent. Only a
  // password box marked invalid counts without a message: another box marked invalid with nothing shown (Capital One's
  // username) is the site's own form check before anything was sent, not a judged password.
  function errorMarkers() {
    return visibleOnly(deepQuery('[role="alert"], [aria-live="assertive"], input[type="password"][aria-invalid="true"]')).filter(function (el) {
      if (attr(el, 'aria-invalid') === 'true') return true;
      var box = el.getBoundingClientRect();
      return box.width > 1 && box.height > 1 && (el.textContent || '').trim().length > 0;
    }).map(function (el) {
      return { el: el, text: attr(el, 'aria-invalid') === 'true' ? '' : (el.textContent || '').trim() };
    });
  }

  // A refusal some sites show only as plain text, or under the username box, with no alert role (G22): a short,
  // visible element whose own text says the sign-in details were wrong. Like the markers above, it counts only when
  // it appeared or changed after MileStone typed, so standing help such as "Forgot your password?" never counts.
  var REFUSAL_WORD = '(?:incorrect|invalid|wrong|not (?:right|valid|recogni[sz]ed)|(?:does ?n[o\u2019\']t|did ?n[o\u2019\']t) match)';
  var REFUSAL_SUBJECT = '(?:password|user ?(?:name|id)|e-?mail|credentials|sign[- ]?in|log[- ]?in|details)';
  var REFUSAL_TEXT = new RegExp('\\b' + REFUSAL_WORD + '\\b[^.!?]{0,60}\\b' + REFUSAL_SUBJECT + '\\b|\\b' +
    REFUSAL_SUBJECT + '\\b[^.!?]{0,60}\\b' + REFUSAL_WORD + '(?:\\b|$)', 'i');

  function plainRefusals() {
    return visibleOnly(deepQuery('p, div, span, small, li, em, strong')).filter(function (el) {
      if (el.children.length > 2) return false;
      var text = (el.textContent || '').trim();
      var box = el.getBoundingClientRect();
      return text.length > 0 && text.length <= MAX_TEXT && box.width > 1 && box.height > 1 && REFUSAL_TEXT.test(text);
    }).map(function (el) { return { el: el, text: (el.textContent || '').trim() }; });
  }

  // What can show a refused password: the accessible markers, plus a refusal written as plain text.
  function signInMarkers() {
    return errorMarkers().concat(plainRefusals());
  }

  // A marker already showing the same thing before the sign-in was typed (a standing notice) is not about this
  // sign-in, so only a marker that appeared or changed since [before] counts. Without [before], every marker counts.
  // [markers] defaults to the accessible markers; a password refusal also passes the plain-text ones.
  function hasVisibleError(before, markers) {
    return (markers || errorMarkers()).some(function (now) {
      return !(before || []).some(function (old) { return old.el === now.el && old.text === now.text; });
    });
  }

  // One box of a code typed one digit per box: a single-character box, or a narrow numeric box with no length limit
  // (United, 2026-12-21: six inputmode="numeric" boxes and no maxlength). The width keeps out ordinary number fields.
  function isDigitBox(el) {
    if (el.readOnly || NOT_CODE.test([attr(el, 'name'), el.id, attr(el, 'aria-label')].join(' '))) return false;
    if (el.maxLength === 1) return true;
    return el.maxLength < 0 && attr(el, 'inputmode') === 'numeric' && el.getBoundingClientRect().width <= 80;
  }

  // A code typed one digit per box: four to eight such boxes in one form or container.
  function digitBoxes() {
    var boxes = visibleOnly(deepQuery(TEXT_INPUTS + ', [type="password"]')).filter(isDigitBox);
    var groups = [];
    boxes.forEach(function (el) {
      var home = el.form || (el.parentElement && el.parentElement.parentElement) || el.parentElement;
      var group = groups.filter(function (g) { return g.home === home; })[0];
      if (group) group.boxes.push(el); else groups.push({ home: home, boxes: [el] });
    });
    var found = groups.filter(function (g) { return g.boxes.length >= 4 && g.boxes.length <= 8; })[0];
    return found ? found.boxes : [];
  }

  function codeFields() {
    var single = visibleOnly(deepQuery('[autocomplete="one-time-code"], ' + TEXT_INPUTS + ', [type="password"]')).filter(isCodeField);
    return single.length ? single : digitBoxes();
  }

  // Sets a value the way typing does, so framework-managed fields notice it.
  function type(el, value) {
    var view = el.ownerDocument.defaultView || window;
    var setter = Object.getOwnPropertyDescriptor(view.HTMLInputElement.prototype, 'value').set;
    el.focus();
    setter.call(el, value);
    el.dispatchEvent(new view.Event('input', { bubbles: true, composed: true }));
    el.dispatchEvent(new view.Event('change', { bubbles: true, composed: true }));
    el.dispatchEvent(new view.FocusEvent('blur', { composed: true }));
    el.dispatchEvent(new view.FocusEvent('focusout', { bubbles: true, composed: true }));
  }

  function tickRememberBoxes() {
    deepQuery('input[type="checkbox"]').forEach(function (box) {
      if (box.checked || box.disabled || !REMEMBER.test(label(box))) return;
      box.click();
    });
  }

  function clickable(pattern) {
    var controls = visibleOnly(deepQuery('button, input[type="submit"], input[type="button"], [role="button"], a[href]'));
    for (var i = 0; i < controls.length; i++) if (pattern.test(label(controls[i]))) return controls[i];
    return null;
  }

  // A button without a type submits its form, so a show-password toggle can come first among the form's buttons.
  // Hyatt's "Sign in with password" is not a button or a link with an address, so any visible element labeled
  // exactly as the route counts. The innermost match is pressed, since a wrapper with the same text sits above
  // the element that listens for the click.
  function passwordRoute() {
    var matches = visibleOnly(deepQuery('button, a, [role="button"], [role="link"], [role="tab"], [tabindex], span, div, p, label'))
      .filter(function (el) { return PASSWORD_ROUTE.test(label(el)); });
    return matches.filter(function (el) {
      return !matches.some(function (other) { return other !== el && el.contains(other); });
    })[0] || null;
  }

  function submitTarget(field) {
    var form = field.form || (field.closest && field.closest('form'));
    var buttons = form ? deepQuery('button, input[type="submit"], input[type="button"], [role="button"]').filter(function (el) {
      return el.form === form || form.contains(el);
    }).filter(isVisible).filter(function (el) {
      return !REVEAL.test(label(el)) && (SUBMIT.test(label(el)) || el.matches('button[type="submit"], input[type="submit"], button:not([type])'));
    }) : [];
    var button = buttons.filter(function (el) { return el.type === 'submit' && SUBMIT.test(label(el)); })[0] ||
      buttons.filter(function (el) { return SUBMIT.test(label(el)); })[0] ||
      buttons.filter(function (el) { return attr(el, 'type').toLowerCase() === 'submit'; })[0] ||
      buttons[0] || clickable(SUBMIT);
    return { form: form, button: button };
  }

  function readyToSubmit(field) {
    if (!field.isConnected || !isVisible(field) || field.disabled || field.readOnly) return false;
    var target = submitTarget(field);
    var form = target.form;
    var fields = form ? Array.prototype.slice.call(form.elements) : [field];
    if (form && (!form.isConnected || !isVisible(form) || attr(form, 'aria-busy') === 'true')) return false;
    if (fields.some(function (el) {
      return !el.disabled && ((el.validity && !el.validity.valid) || attr(el, 'aria-invalid') === 'true' ||
        attr(el, 'aria-busy') === 'true' || !!el.closest('[aria-busy="true"]'));
    })) return false;
    var button = target.button;
    return button ? button.isConnected && isVisible(button) && !button.disabled &&
      attr(button, 'aria-disabled') !== 'true' && !button.closest('[aria-busy="true"]') : !!(form && form.requestSubmit);
  }

  function submitFrom(field, beforeSubmit) {
    var target = submitTarget(field), button = target.button, form = target.form;
    if (button) {
      if (button.disabled || attr(button, 'aria-disabled') === 'true') return false;
      if (beforeSubmit) beforeSubmit();
      button.click();
      return true;
    }
    if (form && form.requestSubmit) {
      if (beforeSubmit) beforeSubmit();
      form.requestSubmit();
      return true;
    }
    return false;
  }

  function isLastNameField(el) {
    if (attr(el, 'autocomplete') === 'family-name') return true;
    return LAST_NAME.test([attr(el, 'name'), el.id, attr(el, 'aria-label'), attr(el, 'placeholder'), label(el)].join(' '));
  }

  function identityFields() {
    return visibleOnly(textFields()).filter(function (el) {
      var hint = [el.type, attr(el, 'name'), el.id, attr(el, 'autocomplete'), attr(el, 'aria-label'), attr(el, 'placeholder')].join(' ');
      return !el.readOnly && !isCodeField(el) && !isLastNameField(el) && IDENTITY.test(hint);
    });
  }

  function hasSignInIdentity() {
    return identityFields().some(function (field) {
      if (attr(field, 'autocomplete').split(/\s+/).indexOf('username') >= 0) return true;
      var form = field.form || field.closest('form');
      return form && visibleOnly(Array.prototype.slice.call(form.querySelectorAll('button, input[type="submit"], [role="button"]')))
        .some(function (el) { return /\b(sign\s*in|log\s*in)\b/i.test(label(el)); });
    });
  }

  // Fill once; the current page run owns readiness, submission and cancellation.
  function fillIdentity(username, lastName, done) {
    var field = identityFields()[0];
    if (!field || !username) return done(null);
    var lastNameField = visibleOnly(textFields()).filter(function (el) {
      return el.ownerDocument === field.ownerDocument && !el.readOnly && isLastNameField(el);
    })[0];
    var fields = ['username'];
    type(field, username);
    if (lastNameField && lastName) { type(lastNameField, lastName); fields.push('lastName'); }
    tickRememberBoxes();
    done(field, fields.join(','));
  }

  // Types the sign-in and returns the field to the current page run without submitting it.
  function fillSignIn(username, password, lastName, done) {
    var passwordField = passwordFields()[0];
    if (!passwordField) return fillIdentity(username, lastName, done);
    var form = passwordField.form || passwordField.closest('form');
    var texts = visibleOnly(textFields()).filter(function (el) {
      return el.ownerDocument === passwordField.ownerDocument && !el.readOnly && !isCodeField(el) &&
        (!form || el.form === form || form.contains(el));
    });
    var lastNameField = texts.filter(isLastNameField)[0];
    var before = texts.filter(function (el) {
      return el !== lastNameField && (el.compareDocumentPosition(passwordField) & Node.DOCUMENT_POSITION_FOLLOWING);
    });
    var identities = texts.filter(function (el) {
      return el !== lastNameField && IDENTITY.test([attr(el, 'name'), el.id, attr(el, 'autocomplete'), attr(el, 'aria-label'), fieldLabel(el)].join(' '));
    });
    var usernameField = identities.length === 1 ? identities[0] : before[before.length - 1];
    var fields = [];
    if (usernameField && username) { type(usernameField, username); fields.push('username'); }
    if (lastNameField && lastName) { type(lastNameField, lastName); fields.push('lastName'); }
    type(passwordField, password);
    fields.push('password');
    tickRememberBoxes();
    done(passwordField, fields.join(','));
  }

  function fillCode(code) {
    var fields = codeFields();
    if (!fields.length) return false;
    var boxes = fields.length > 1 && fields.every(isDigitBox) ? fields : [fields[0]];
    if (boxes.length > 1) {
      if (code.length !== boxes.length) return false;
      boxes.forEach(function (box, i) { type(box, code.charAt(i)); });
    } else {
      type(boxes[0], code);
    }
    tickRememberBoxes();
    var last = boxes[boxes.length - 1];
    return last.isConnected ? submitFrom(last) : true;
  }

  // After MileStone's own sign-in: accept "remember this device" and pick the personal account. Verification methods
  // are chosen by the app from the reported inventory (ADR-0012), never here.
  function stepAfterSignIn(state) {
    var save = clickable(SAVE_DEVICE);
    if (save && !state.savedDevice) {
      state.savedDevice = true;
      tickRememberBoxes();
      save.click();
      return;
    }
    var later = clickable(NOT_NOW);
    if (later && !state.declinedDevice && DEVICE_PROMPT.test((document.body && document.body.innerText) || '')) {
      state.declinedDevice = true;
      later.click();
      return;
    }
    var personal = clickable(PERSONAL);
    if (personal && !state.choseAccount && clickable(BUSINESS)) {
      state.choseAccount = true;
      personal.click();
      return;
    }
  }

  // ---- Commands from the app's verification router (ADR-0012) -----------------------------------------------
  // Only an allowlisted continue control is ever pressed, and never one that reports, locks or recovers the account.
  var CONTINUE_ALLOW = /^(send( (the |my |a )?(one.time |verification |security )?code)?|continue|next|submit|verify|get (a )?code|text me( the code)?|e-?mail me( the code)?|send (text|e-?mail)( message)?|send notification)$/i;
  // Controls that change the account rather than choose a method are never pressed, even when their label also names
  // a method ("Stop text messages", "Update phone for text messages").
  var CONTROL_DENY = /\b(not me|wasn['\u2019]?t me|report|lock|freeze|recover|reset|cancel|stop|opt[- ]?out|unsubscribe|remove|delete|update|change|edit|disable|turn off)\b/i;
  var CHOICE_ROLES = /^(radio|option|menuitemradio|tab)$/i;

  function isChoice(el) {
    return (el.tagName === 'INPUT' && el.type === 'radio') || CHOICE_ROLES.test(attr(el, 'role')) || el.tagName === 'LABEL' || el.tagName === 'LI';
  }

  function selected(el) {
    if (el.tagName === 'INPUT') return !!el.checked;
    return attr(el, 'aria-checked') === 'true' || attr(el, 'aria-selected') === 'true';
  }

  function continueControl() {
    var controls = visibleOnly(deepQuery('button, input[type="submit"], [role="button"]')).filter(function (el) {
      return !el.disabled && attr(el, 'aria-disabled') !== 'true';
    });
    for (var i = 0; i < controls.length; i++) {
      var text = label(controls[i]);
      if (CONTINUE_ALLOW.test(text) && !CONTROL_DENY.test(text)) return controls[i];
    }
    return null;
  }

  // Acts on one method of the current inventory: the control is classified again at click time, so a control that
  // moved or changed meaning is never pressed; a stale or ambiguous command makes the page report its offer again.
  function useMethod(message, state) {
    if (message.inventoryId !== state.inventoryId) { state.postedSig = null; return; }
    var found = methodControls().filter(function (f) { return f.method === message.method; });
    if (found.length !== 1 || CONTROL_DENY.test(label(found[0].el))) { state.postedSig = null; return; }
    var el = found[0].el;
    state.currentMethod = message.method;
    el.click();
    post({ type: 'methodStarted', method: message.method, nonce: state.nonce });
    if (!isChoice(el)) return;
    // A choice must read as selected before anything is sent, so a pre-selected default is never what goes out.
    if (!selected(el) && el.tagName === 'INPUT') el.checked = true;
    if (el.tagName === 'INPUT' && !selected(el)) { state.postedSig = null; return; }
    var go = continueControl();
    if (!go) { post({ type: 'unknownStep', nonce: state.nonce }); return; }
    go.click();
  }

  function anotherWay(message, state) {
    if (message.inventoryId && message.inventoryId !== state.inventoryId) { state.postedSig = null; return; }
    var control = clickable(ANOTHER_WAY);
    if (!control || CONTROL_DENY.test(label(control))) { post({ type: 'anotherWayMissing', nonce: state.nonce }); return; }
    state.postedSig = null;
    state.inventorySig = null;
    control.click();
  }

  // While an app approval is awaited: a page saying the request was denied ends that method; nothing is pressed.
  var APPROVAL_DENIED = /\b(request|sign.?in|log.?in|attempt)\b.{0,30}\b(was |has been )?(denied|declined|rejected)\b|\byou (denied|declined|rejected)\b/i;

  function checkApprovalDenied(state) {
    if (state.currentMethod !== 'APP_APPROVAL' || state.deniedSent) return;
    if (!pageNotices().some(function (text) { return APPROVAL_DENIED.test(text); })) return;
    state.deniedSent = true;
    post({ type: 'methodResult', method: 'APP_APPROVAL', outcome: 'DENIED', nonce: state.nonce });
  }

  // After the app entered a code: the same code box back with a new error means the site rejected it.
  function checkCodeRejected(state) {
    if (!state.codeEnteredAt || state.rejectionSent || Date.now() - state.codeEnteredAt < REJECTION_SETTLE_MS) return;
    if (!codeFields().length || !hasVisibleError(state.markersBeforeCode)) return;
    state.rejectionSent = true;
    post({ type: 'methodResult', method: state.currentMethod || 'SMS_CODE', outcome: 'REJECTED', nonce: state.nonce });
  }

  // ---- Verification inventory and robot checks (v0.9.0, ADR-0012) ------------------------------------------
  // What a verification page offers, posted as method names and counts only, never labels. Precedence keeps one
  // control from counting as two methods: an "authenticator app" is AUTHENTICATOR, not APP_APPROVAL.
  var VERIFICATION_HEADING = /\b(verification|verify|security code|one.time code|confirm your identity|confirm (?:it['\u2019]s|this is) you|secure your account|multi[ -]?factor authentication|two[ -]step verification|receive.*code)\b/i;
  var METHOD_PATTERNS = [
    ['AUTHENTICATOR', /\bauthenticator\b/i],
    ['PASSKEY', /\b(pass ?key|security key)\b/i],
    ['VOICE_CALL', /\b(voice( call)?|call me|phone call)\b/i],
    ['EMAIL_CODE', /\be-?mail\b/i],
    ['SMS_CODE', /\b(text( message)?|sms)\b/i],
    ['APP_APPROVAL', /\b(send|push)\b.{0,30}\bnotification\b|\bnotification\b.{0,30}\b(device|phone)\b|\b(approve|confirm|use|open|sign in|verify)\b.{0,30}\b(mobile|banking|our|the|your|[a-z]+) app\b/i]
  ];
  var ANOTHER_WAY = /^(try (another|a different) way|choose (a )?(different|another) (method|option|way)|(other|more) (options|ways)|use (a )?different (method|option))$/i;
  var ALREADY_SENT = /\b(we (have |'ve |just )?sent|was sent|has been sent|we texted|we e-?mailed)\b/i;
  var APPROVAL_SENT = /\b(we (have |'ve |just )?sent|check your|open your|waiting for)\b.{0,40}\b(notification|push|approval|app)\b|\bapprove (the|this|your) (sign.?in|request|login)\b/i;
  var INVENTORY_SETTLE_MS = 750;
  var REJECTION_SETTLE_MS = 1500;
  var UNKNOWN_SETTLE_MS = 2000;

  function methodOf(text) {
    if (!text || EMAIL_SETUP.test(text)) return null;
    for (var i = 0; i < METHOD_PATTERNS.length; i++) if (METHOD_PATTERNS[i][1].test(text)) return METHOD_PATTERNS[i][0];
    return null;
  }

  // Method controls: radios, buttons, links and labels, outermost duplicates removed (a label wrapping its radio).
  function methodControls() {
    var controls = visibleOnly(deepQuery('input[type="radio"], button, [role="radio"], [role="button"], [role="link"], [role="option"], label, a[href]'));
    var found = [];
    controls.forEach(function (el) {
      var method = methodOf(label(el));
      if (!method) return;
      var target = el.control || el;
      if (found.some(function (f) { return f.el === target || f.el.contains(target) || target.contains(f.el); })) return;
      found.push({ el: target, method: method });
    });
    return found;
  }

  // Short visible text on the page (headings, paragraphs, labels), compared inside the page only.
  function pageNotices() {
    return visibleOnly(deepQuery('h1, h2, h3, h4, legend, [role="heading"], p, label, [role="status"]'))
      .map(function (el) { return (el.textContent || '').replace(/\s+/g, ' ').trim(); })
      .filter(function (text) { return text.length > 0 && text.length <= 240; });
  }

  function isVerificationPage() {
    return deepQuery('h1, h2, h3, legend, [role="heading"]').some(function (el) {
      return isVisible(el) && VERIFICATION_HEADING.test(label(el));
    });
  }

  // Posts what a verification page offers once its offer has held still; nothing here clicks or types. Returns true
  // while an offer is still settling, so no verification decision is taken on a partial page.
  function reportVerification(state, config) {
    if (hasVisiblePasswordField()) { state.inventorySig = null; return false; }
    var verificationPage = isVerificationPage();
    if (!config.afterSignIn && !verificationPage) { state.inventorySig = null; return false; }
    var notices = pageNotices();
    var sig, message;
    if (codeFields().length) {
      var sent = notices.filter(function (text) { return ALREADY_SENT.test(text); });
      if (!sent.length) { state.inventorySig = null; return false; }
      var channels = [];
      if (sent.some(function (text) { return /\b(text|sms|phone|mobile)\b/i.test(text); })) channels.push('SMS_CODE');
      if (sent.some(function (text) { return /\be-?mail/i.test(text); })) channels.push('EMAIL_CODE');
      if (!channels.length) { state.inventorySig = null; return false; }
      sig = 'codeSent:' + channels.join(',');
      message = { type: 'codeSent', channels: channels };
    } else {
      var counts = {};
      methodControls().forEach(function (found) { counts[found.method] = Math.min(9, (counts[found.method] || 0) + 1); });
      var names = Object.keys(counts).sort();
      var anotherWay = !!clickable(ANOTHER_WAY);
      if (names.length) {
        sig = 'methods:' + names.map(function (n) { return n + counts[n]; }).join(',') + ':' + anotherWay;
        message = { type: 'methods', counts: counts, anotherWay: anotherWay };
      } else if (notices.some(function (text) { return APPROVAL_SENT.test(text); })) {
        sig = 'approvalPending';
        message = { type: 'approvalPending' };
      } else if (verificationPage && clickable(EMAIL_SETUP)) {
        // Setting up an email address is a security change only the user makes (sign-in recovery handbook).
        sig = 'emailSetup';
        message = { type: 'verification' };
      } else if (verificationPage) {
        sig = 'unknownStep';
        message = { type: 'unknownStep' };
      } else {
        state.inventorySig = null;
        return false;
      }
    }
    if (sig !== state.inventorySig) {
      state.inventorySig = sig;
      state.inventorySince = Date.now();
      return sig !== 'unknownStep';
    }
    if (sig === state.postedSig) return false;
    // An unknown step is not a reason to hold back other decisions; a settling inventory is.
    var settle = sig === 'unknownStep' ? UNKNOWN_SETTLE_MS : INVENTORY_SETTLE_MS;
    if (Date.now() - state.inventorySince < settle) return sig !== 'unknownStep';
    state.postedSig = sig;
    if (message.type === 'approvalPending') state.currentMethod = 'APP_APPROVAL';
    message.nonce = config.nonce;
    if (message.type === 'methods') message.inventoryId = ++state.inventoryId;
    post(message);
    return false;
  }

  // A visible robot check. An invisible reCAPTCHA badge or a Turnstile widget that checks silently is not one.
  var CHALLENGE_TEXT = /\b(i['\u2019]?m not a robot|verify (that )?you(?:['\u2019]re| are) (a )?human|select all (the )?(images|squares)|press (&|and) hold)\b/i;

  function largeEnough(el) {
    if (!isVisible(el)) return false;
    var box = el.getBoundingClientRect();
    return box.width > 40 && box.height > 40;
  }

  function hasVisibleChallenge() {
    var text = pageNotices().concat(visibleOnly(deepQuery('button, [role="checkbox"], [role="button"]')).map(label));
    var humanText = text.some(function (t) { return CHALLENGE_TEXT.test(t); });
    if (humanText) return true;
    var frames = deepQuery('iframe');
    for (var i = 0; i < frames.length; i++) {
      var src = attr(frames[i], 'src');
      if (!src || !largeEnough(frames[i])) continue;
      if (/(google\.com|recaptcha\.net)\/recaptcha\//i.test(src)) {
        if (/\/bframe/i.test(src) || (/\/anchor/i.test(src) && !/[?&]size=invisible\b/i.test(src))) return true;
        continue;
      }
      if (/(^|\.)hcaptcha\.com\//i.test(src.replace(/^https?:\/\//, '.')) || /(arkoselabs\.com|funcaptcha\.com|captcha\.px-cdn\.net|captcha-delivery\.com|_incapsula_resource)/i.test(src)) return true;
    }
    return visibleOnly(deepQuery('#px-captcha, #sec-cpt-if, #sec-if-cpt, awswaf-captcha')).some(largeEnough);
  }

  function findMatches(config) {
    if (config.strategy === 'XPATH') {
      var snapshot = document.evaluate(config.expression, document, null, XPathResult.ORDERED_NODE_SNAPSHOT_TYPE, null);
      var nodes = [];
      for (var i = 0; i < snapshot.snapshotLength; i++) nodes.push(snapshot.snapshotItem(i));
      return nodes;
    }
    return Array.prototype.slice.call(document.querySelectorAll(config.expression));
  }

  function start(config) {
    var done = false;
    var loginSent = false;
    var candidate = null;
    var stableTimer = null;
    var observer = new MutationObserver(check);

    var loginScanTimer = null;
    var pendingSubmit = null;

    function finish(message) {
      if (done) return;
      done = true;
      pendingSubmit = null;
      observer.disconnect();
      clearTimeout(stableTimer);
      clearTimeout(timeoutTimer);
      clearTimeout(loginScanTimer);
      clearInterval(frameScanTimer);
      if (message) post(message);
    }

    var codeSent = false;
    var passwordSince = null;
    // Set once this page submitted the saved sign-in without leaving, as single-page sign-in forms do.
    var submittedHere = false;
    var submittedField = null;
    // The error markers on screen just before the saved sign-in was typed on this page.
    var markersBeforeFill = null;
    var pressedAgain = false;
    var afterState = { savedDevice: false, choseAccount: false, nonce: config.nonce, afterSignIn: config.afterSignIn, allowTextDelivery: config.allowTextDelivery, inventorySig: null, inventorySince: 0, postedSig: null, inventoryId: 0, currentMethod: null, codeEnteredAt: 0, markersBeforeCode: null, rejectionSent: false, deniedSent: false };
    var startedAt = Date.now();
    var openedSignIn = false;
    var signedOutSeenAt = null;
    var revealed = false;
    var choseRoute = false;
    var identitySince = null;
    var identitySent = false;
    var challengeSent = false;

    // The deep scan walks every element, so it runs at most every LOGIN_SCAN_MS rather than on each mutation.
    function scheduleLoginScan() {
      if (loginScanTimer) return;
      loginScanTimer = setTimeout(function () {
        loginScanTimer = null;
        if (done) return;
        // A hidden sign-in stops at a visible robot check before typing or pressing anything (ADR-0012).
        if (config.handleVerification && hasVisibleChallenge()) {
          pendingSubmit = null;
          if (!challengeSent) {
            challengeSent = true;
            post({ type: 'challenge', nonce: config.nonce });
          }
          return;
        }
        tryPendingSubmit();
        if (done) return;
        var passwordVisible = hasVisiblePasswordField();
        if (!passwordVisible) passwordSince = null;
        // A catalog-verified account marker reports signed-out state without clicking a generic link.
        // Reuse the account-menu settling period; transient boot state and verification forms do not qualify.
        var signedOut = !config.openSignIn && !config.afterSignIn && config.signedOutSelector &&
          !passwordVisible && !codeFields().length && document.readyState === 'complete' &&
          visibleOnly(deepQuery(config.signedOutSelector)).length > 0 && !read();
        if (!signedOut) signedOutSeenAt = null;
        else if (signedOutSeenAt === null) signedOutSeenAt = Date.now();
        if (!loginSent && signedOutSeenAt !== null && Date.now() - signedOutSeenAt >= OPEN_SIGN_IN_MS) {
          loginSent = true;
          post({ type: 'login', nonce: config.nonce });
          return;
        }
        if (passwordVisible && !loginSent) {
          // After MileStone submitted a sign-in, a password box still showing seconds later means it was refused.
          passwordSince = passwordSince || Date.now();
          var wait = submittedHere ? SAME_PAGE_REFUSAL_MS : config.afterSignIn ? REFUSAL_MS : LOGIN_SETTLE_MS;
          if (Date.now() - passwordSince < wait) return;
          if (!submittedHere && !config.afterSignIn && document.readyState !== 'complete' && Date.now() - passwordSince < PAGE_READY_CAP_MS) return;
          // A persistent form is classified from the issuer's response; never press a password submit twice.
          loginSent = true;
          // Only a form showing the site's error counts as a refused password; one without could be the site
          // sending the sign-in back for another reason, which a later attempt may get past.
          var refused = submittedHere ? hasVisibleError(markersBeforeFill, signInMarkers()) : config.afterSignIn && hasVisibleError(null, signInMarkers());
          post({ type: refused ? 'refused' : 'login', nonce: config.nonce });
          return;
        }
        if (config.watchCodes && !codeSent && !passwordVisible && codeFields().length) {
          codeSent = true;
          // Explicit email/authenticator labels are not evidence that an SMS will arrive.
          var codeContext = visibleOnly(deepQuery('h1, h2, h3, legend, [role="heading"]')).concat(codeFields()).map(label).join(' ');
          var externalCode = /\b(e-?mail(?:ed)?|authenticator)\b/i.test(codeContext) && !CHOOSE_TEXT.test(codeContext);
          post({ type: externalCode ? 'verification' : 'code', nonce: config.nonce });
        }
        var route = config.openSignIn && !choseRoute && !passwordVisible ? passwordRoute() : null;
        if (route) {
          choseRoute = true;
          route.click();
        } else if (!passwordVisible && !codeFields().length && hasSignInIdentity()) {
          // A username-only step: asked for once per page, and never answered by pressing its "Sign in" button empty.
          identitySince = identitySince || Date.now();
          if (!identitySent && Date.now() - identitySince >= LOGIN_SETTLE_MS) {
            identitySent = true;
            post({ type: 'login', nonce: config.nonce });
          }
        } else if (config.openSignIn && !openedSignIn && !passwordVisible && Date.now() - startedAt >= OPEN_SIGN_IN_MS && !codeFields().length && !read()) {
          var opener = clickable(OPEN_SIGN_IN);
          if (opener) {
            openedSignIn = true;
            opener.click();
          }
        }
        if (config.afterSignIn || config.handleVerification) {
          checkCodeRejected(afterState);
          checkApprovalDenied(afterState);
          if (!reportVerification(afterState, config)) stepAfterSignIn(afterState);
        }
        if (config.reveal && !revealed && !passwordVisible && Date.now() - startedAt >= REVEAL_MS && !read()) {
          var revealer = visibleOnly(deepQuery(config.reveal))[0];
          if (revealer) {
            revealed = true;
            revealer.click();
          }
        }
      }, LOGIN_SCAN_MS);
    }

    function reportFilled(submitted, fields) {
      if (done) return;
      var message = { type: 'filled', submitted: submitted, nonce: config.nonce };
      if (fields) message.fields = fields;
      post(message);
    }

    function tryPendingSubmit() {
      if (done || !pendingSubmit || !readyToSubmit(pendingSubmit.field)) return;
      var pending = pendingSubmit;
      pendingSubmit = null;
      submitFrom(pending.field, function () {
        // Acknowledge before the control can navigate; never leave a submit action outside this run.
        if (pending.fields.split(',').indexOf('password') >= 0) {
          submittedHere = true;
          armTimeout();
        }
        loginSent = false;
        passwordSince = null;
        reportFilled(true, pending.fields);
      });
    }

    function command(message) {
      if (message.command === 'fill' && typeof message.password === 'string') {
        if (pendingSubmit) return;
        markersBeforeFill = signInMarkers();
        fillSignIn(typeof message.username === 'string' ? message.username : '', message.password,
          typeof message.lastName === 'string' ? message.lastName : '', function (field, fields) {
          if (done) return;
          if (!field) return reportFilled(false, fields);
          if (fields) post({ type: 'prepared', fields: fields, nonce: config.nonce });
          pendingSubmit = { field: field, fields: fields };
          scheduleLoginScan();
        });
      } else if (message.command === 'code' && typeof message.code === 'string') {
        afterState.markersBeforeCode = errorMarkers();
        afterState.codeEnteredAt = Date.now();
        afterState.rejectionSent = false;
        reportFilled(fillCode(message.code));
      } else if (message.command === 'useMethod' && typeof message.method === 'string' && typeof message.inventoryId === 'number') {
        // A new method leads to a new code box, which is reported again.
        codeSent = false;
        useMethod(message, afterState);
      } else if (message.command === 'anotherWay' && typeof message.inventoryId === 'number') {
        codeSent = false;
        anotherWay(message, afterState);
      }
    }

    function read() {
      var matches = findMatches(config);
      if (!matches.length) return null;
      var raw = (matches[0].textContent || '').trim().slice(0, MAX_TEXT);
      // Every balance has a digit; text without one is the page still loading (United), so keep waiting.
      if (!raw || PLACEHOLDER.test(raw) || !/\d/.test(raw)) return null;
      return { raw: raw, matchCount: matches.length };
    }

    function check() {
      if (done) return;
      scheduleLoginScan();
      var current = read();
      if (current && candidate && current.raw === candidate.raw && current.matchCount === candidate.matchCount) return;
      candidate = current;
      clearTimeout(stableTimer);
      if (!current) return;
      stableTimer = setTimeout(function () {
        var settled = read();
        if (settled && settled.raw === candidate.raw && settled.matchCount === candidate.matchCount) {
          finish({ type: 'balance', raw: settled.raw, matchCount: settled.matchCount, nonce: config.nonce });
        }
      }, /^0+$/.test(current.raw.replace(/\D/g, '')) ? ZERO_STABLE_MS : STABLE_MS);
    }

    var timeoutTimer = null;
    // A submitted password gets its own response window; the password is never submitted twice on this page.
    function armTimeout() {
      clearTimeout(timeoutTimer);
      timeoutTimer = setTimeout(function () {
        // A late fill can leave less time than the refusal settle; keep an already visible new error.
        if (submittedHere && hasVisiblePasswordField() && hasVisibleError(markersBeforeFill, signInMarkers())) {
          finish({ type: 'refused', nonce: config.nonce });
          return;
        }
        finish({ type: 'timeout', awaitingInput: hasVisibleEntryField(), nonce: config.nonce });
      }, config.timeoutMs);
    }
    armTimeout();
    // Changes inside a frame do not reach this document's observer, so framed sign-in boxes are polled.
    var frameScanTimer = setInterval(scheduleLoginScan, FRAME_SCAN_MS);
    observer.observe(document, { childList: true, subtree: true, characterData: true, attributes: true });
    check();
    return {
      nonce: config.nonce,
      stop: function () { finish(null); },
      command: function (message) { if (!done) command(message); },
    };
  }

  // ---- Benefits read mode (ADR-0008) ----------------------------------------------------------------------
  // Reads the card switcher's names and last digits, tracker containers, and benefits-list entries, each from a
  // named element given in the config. Presses only existing controls (the switcher, a card option, the page's own
  // benefits-activity or view-all link). Never reads input values, cookies, storage, or link query strings, and strips
  // identifier-like text before posting.
  var BENEFITS_STABLE_MS = 2000;
  var BENEFITS_SCAN_MS = 400;
  var MAX_CARDS = 20;
  var MAX_TRACKERS = 60;
  var MAX_LISTED = 150;
  var MAX_HIGHLIGHTS = 20;
  var DIGIT_RUN = /\d+(?:[ .\-Ã‚Â ]+\d+)*/g;
  var LONG_TOKEN = /[^\s"'<>]{8,}/g;
  var KEY_RUN = /(^|[^A-Za-z0-9])([A-Z0-9]{10,})(?=$|[^A-Za-z0-9])/g;
  // A dollar amount such as "$1,234.56" or "$150,000" is never an identifier, so the long-token rule skips it.
  var MONEY = /^\(?[-+]?\$\d{1,3}(?:,\d{3})*(?:\.\d{2})?[).,;:]?$/;
  var EMPTY_STABLE_MS = 6000;
  // ADR-0008, 2026-11-12 clarification: caps per page kind and for a card switch.
  var KIND_CAP_MS = { rewards: 15000, activity: 20000, viewAll: 20000 };
  var SWITCH_CAP_MS = 12000;
  var HANDOFF_MAX_AGE_MS = 30000;
  // Diagnostics only: the time on this document is measured from when this script started on it.
  var DOCUMENT_STARTED_AT = Date.now();
  var MAX_WAITED_MS = 120000;
  // What the last run on this document pressed, so the run that starts after the address change knows.
  // Lives only in this document's script; a new document starts without it.
  var handoff = null;

  function stripIdentifiers(text) {
    return text
      .replace(DIGIT_RUN, function (run) { return run.replace(/\D/g, '').length >= 6 ? '#' : run; })
      .replace(LONG_TOKEN, function (token) { return !MONEY.test(token) && token.replace(/\D/g, '').length >= 4 ? '#' : token; })
      .replace(KEY_RUN, function (all, before, run) { return /\d/.test(run) ? before + '#' : all; });
  }

  function clean(el, max) {
    if (!el) return null;
    var text = stripIdentifiers((el.textContent || '').replace(/\s+/g, ' ').trim());
    return text ? text.slice(0, max) : null;
  }

  // ---- Benefit terms (v0.10.0 Phase 5) ----------------------------------------------------------------------------
  // Terms are read only: text is taken from a terms container, nothing is clicked, and footnote markers (sup) are
  // left out of titles. Each benefit's terms travel in their own message, capped, so no message grows past its limit.
  var TERMS_MAX = 16384;
  var MAX_TERMS_HEADINGS = 200;

  function titleWithoutNotes(el) {
    if (!el) return null;
    var copy = el.cloneNode(true);
    Array.prototype.forEach.call(copy.querySelectorAll('sup'), function (note) { note.remove(); });
    return clean(copy, MAX_TEXT);
  }

  // Text of terms content: one line per block element or line break; form controls and buttons are skipped.
  function termsText(nodes) {
    var parts = [];
    function visit(node) {
      if (node.nodeType === 3) { parts.push(node.data); return; }
      if (node.nodeType !== 1) return;
      var tag = node.tagName;
      if (/^(SCRIPT|STYLE|NOSCRIPT|TEMPLATE|BUTTON|INPUT|SELECT|TEXTAREA)$/.test(tag)) return;
      if (tag === 'BR') { parts.push('\n'); return; }
      var block = /^(P|DIV|LI|UL|OL|H[1-6]|TR|SECTION|TABLE)$/.test(tag);
      if (block) parts.push('\n');
      if (tag === 'LI') parts.push('- ');
      for (var child = node.firstChild; child; child = child.nextSibling) visit(child);
      if (block) parts.push('\n');
    }
    nodes.forEach(visit);
    var text = parts.join('').split('\n').map(function (line) {
      return stripIdentifiers(line.replace(/[ \t\u00a0]+/g, ' ').trim());
    }).join('\n').replace(/\n{3,}/g, '\n\n').trim();
    return text.slice(0, TERMS_MAX);
  }

  function postTerms(title, terms, nonce) {
    if (title && terms) post({ type: 'benefitTerms', title: title, terms: terms, nonce: nonce });
  }

  // A card product's terms page (Amex): each heading, then the text up to the next heading. Waits until the headings
  // hold still for a moment, then reports every benefit and ends with the heading count.
  function startBenefitTerms(config) {
    var s = config.selectors || {};
    var done = false;
    var last = -1;
    var stableSince = Date.now();
    function finish(message) {
      if (done) return;
      done = true;
      clearInterval(timer);
      clearTimeout(cap);
      if (message) post(message);
    }
    function headings() {
      return s.termsHeading ? Array.prototype.slice.call(document.querySelectorAll(s.termsHeading)) : [];
    }
    function report() {
      if (done) return;
      // Stop scanning before posting, so a page that makes reading throw is never reported twice.
      done = true;
      clearInterval(timer);
      clearTimeout(cap);
      var heads = [];
      try {
        heads = headings().slice(0, MAX_TERMS_HEADINGS);
        heads.forEach(function (head, i) {
          var nextHead = heads[i + 1] || null;
          var nodes = [];
          for (var node = head.nextSibling; node && node !== nextHead; node = node.nextSibling) {
            if (nextHead && node.nodeType === 1 && node.contains(nextHead)) break;
            nodes.push(node);
          }
          postTerms(titleWithoutNotes(head), termsText(nodes), config.nonce);
        });
      } catch (e) {
        // A page that could not be read fails as a whole, so a partial set never replaces the stored terms.
        post({ type: 'benefitsUnreadable', why: 'page', nonce: config.nonce });
        return;
      }
      post({ type: 'termsDone', headings: heads.length, nonce: config.nonce });
    }
    function scan() {
      var count = headings().length;
      if (count === 0 || count !== last) { last = count; stableSince = Date.now(); return; }
      if (document.readyState === 'complete' && Date.now() - stableSince >= 1500) report();
    }
    var timer = setInterval(scan, 400);
    var cap = setTimeout(report, Math.max(1000, config.timeoutMs || 15000));
    return {
      nonce: config.nonce,
      stop: function () { finish(null); },
      command: function () {},
    };
  }

  function lastDigitsOf(el) {
    var text = el ? (el.textContent || '').replace(/\D/g, '') : '';
    return /^\d{4,5}$/.test(text) ? text : null;
  }

  // ---- Page expansion (ADR-0008, 2026-12-13 clarification) ------------------------------------------------------
  // A benefits page can keep part of its list behind an in-page "Show more", "View more", "See all" or "Load more"
  // control. Every benefits read presses such controls until the page shows nothing new, then reads, with no rule for
  // any one card. Only a control that stays on the page is pressed: a button, never a link to another address, never
  // one in the site's navigation or a dialog, and never one whose label names an offer, an enrollment or another
  // account action.
  var EXPAND_LABEL = /^(show|view|see|load)\s+(more|all)\b/i;
  var EXPAND_EXCLUDED = /offer|enrol|\badd\b|activat|apply|redeem|term|transaction|statement|payment|activity/i;
  var MAX_EXPANSIONS = 12;
  var MAX_BARS = 999;

  function expandLabel(el) {
    var text = (el.getAttribute('aria-label') || el.getAttribute('label') || el.getAttribute('text') ||
      el.getAttribute('accessible-text') || el.textContent || '').replace(/\s+/g, ' ').trim();
    return text.length <= 40 ? text : '';
  }

  // The next expand control to press, or null. [pressed] holds each control already pressed with the page shape at
  // that press, so a "Load more" that stays on the page is pressed again only after the page grew. [skip] leaves out
  // controls of a section the reader does not need.
  function nextExpander(pressed, shape, skip) {
    if (pressed.length >= MAX_EXPANSIONS) return null;
    var all = deepQuery('button, [role="button"], mds-button');
    for (var i = 0; i < all.length; i++) {
      var el = all[i];
      if (el.disabled || el.getAttribute('aria-expanded') === 'true' || !isVisible(el)) continue;
      if (el.closest && el.closest('nav, header, footer, [role="navigation"], [role="dialog"], a[href]')) continue;
      var label = expandLabel(el);
      if (!EXPAND_LABEL.test(label) || EXPAND_EXCLUDED.test(label) || (skip && skip(el))) continue;
      var again = pressed.some(function (p) { return p.el === el && p.shape === shape; });
      if (!again) return el;
    }
    return null;
  }

  // Bars of any kind on the page, for the count-only diagnostics: more bars than read trackers means some progress
  // sits outside the tracker selector.
  function progressBars() {
    // A component bar draws its own role="progressbar" inside, so the role counts only where no bar element exists.
    return deepQuery('progress, mds-progress-bar').length || deepQuery('[role="progressbar"]').length;
  }

  function startBenefits(config) {
    var s = config.selectors || {};
    var done = false;
    var startedAt = Date.now();
    var cardsSent = !config.listCards;
    var switchStartedAt = null;
    var fingerprintBefore = null;
    var viaSwitch = false;
    var listedBefore = null;
    var followedActivity = false;
    var signature = null;
    var stableSince = 0;
    var scrolledTo = 0;
    var lastCards = null;
    // The expand controls pressed on this page.
    var expanded = [];

    function finish(message) {
      if (done) return;
      done = true;
      clearInterval(timer);
      if (message) post(message);
    }

    function selectedDigits() {
      var display = document.querySelector(s.selected);
      return lastDigitsOf(display && display.querySelector(s.optionDigits));
    }

    function options() {
      return Array.prototype.slice.call(document.querySelectorAll(s.option)).filter(function (el) {
        return el.querySelector(s.optionDigits);
      });
    }

    function readCards() {
      var list = options();
      var cards = [];
      var complete = list.length > 0 && list.length <= MAX_CARDS;
      list.slice(0, MAX_CARDS).forEach(function (el) {
        var digits = lastDigitsOf(el.querySelector(s.optionDigits));
        var name = clean(el.querySelector(s.optionName), 80);
        if (!digits || !name) { complete = false; return; }
        cards.push({ name: name, lastDigits: digits });
      });
      return { cards: cards, complete: complete };
    }

    function openSwitcher() {
      var box = document.querySelector(s.combobox);
      if (box && !options().length) box.click();
    }

    function closeSwitcher() {
      var box = document.querySelector(s.combobox);
      if (box && options().length) box.click();
    }

    function groupOf(el) {
      var heading = null;
      var all = document.querySelectorAll('h2');
      for (var i = 0; i < all.length; i++) {
        if (all[i].compareDocumentPosition(el) & Node.DOCUMENT_POSITION_FOLLOWING) heading = all[i];
      }
      return clean(heading, 60);
    }

    function readTracker(el) {
      var spentSection = el.querySelector(s.trackerSpentSection);
      var period = null;
      var label = null;
      if (spentSection) {
        var spans = spentSection.querySelectorAll('span');
        for (var i = 0; i < spans.length; i++) {
          if (spans[i].matches(s.trackerSpent)) continue;
          var text = clean(spans[i], 40);
          if (!text) continue;
          if (/^[A-Za-z]{3,9}(\s*[-Ã¢â‚¬â€œ]\s*[A-Za-z]{3,9})?$/.test(text) && /^(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)/i.test(text)) period = text;
          else if (!label && /^[A-Za-z ]{2,20}$/.test(text)) label = text;
        }
      }
      var progress = el.querySelector('progress');
      var max = progress ? parseFloat(progress.getAttribute('max')) : NaN;
      var spent = clean(el.querySelector(s.trackerSpent), 40);
      // A membership credit has no spent field; its badge states what was earned this year ("Earned this Year: $N").
      // Other badges on the page ("Enrolled", "Enrollment Required") never start with "Earned" and are ignored.
      if (!spent && s.trackerBadge) {
        var badges = el.querySelectorAll(s.trackerBadge);
        for (var b = 0; b < badges.length && !spent; b++) {
          // The amount comes from the whole badge, so a long label never cuts it mid-number; "$1.5K" is not read.
          var badgeMatch = /^earned\b[^$]{0,60}\$\s?(\d{1,3}(?:,\d{3})*|\d+)(\.\d{2})?(?![\d.,]*[kKmMbB]\b)/i.exec(clean(badges[b], 120) || '');
          if (badgeMatch) {
            spent = '$' + badgeMatch[1] + (badgeMatch[2] || '') + ' earned';
            label = 'earned';
          }
        }
      }
      return {
        group: groupOf(el),
        title: clean(el.querySelector(s.trackerHeading), 120),
        spent: spent,
        remaining: clean(el.querySelector(s.trackerRemaining), 60),
        target: isFinite(max) && max > 0 && max < 1e7 ? max : null,
        period: period,
        label: label,
        done: !!el.querySelector(s.trackerDone),
        description: clean(el.querySelector(s.trackerDescription), 300),
      };
    }

    function readListed() {
      var seen = {};
      var entries = [];
      Array.prototype.slice.call(document.querySelectorAll(s.listLink)).forEach(function (link) {
        var heading = link.querySelector('h4');
        if (!heading || entries.length >= MAX_LISTED) return;
        var parts = (link.pathname || '').split('/');
        var at = parts.indexOf('detail');
        var slug = at >= 0 && /^[A-Za-z0-9+-]{1,80}$/.test(parts[at + 1] || '') ? parts[at + 1] : null;
        if (!slug || seen[slug]) return;
        seen[slug] = true;
        // The entry is the largest ancestor holding exactly one "Learn more" link: the ribbon sits in its picture branch.
        var root = link;
        while (root.parentElement && root.parentElement.querySelectorAll(s.listMore).length <= 1) root = root.parentElement;
        if (!root.querySelector(s.listMore)) return;
        var ribbon = null;
        var marks = root.querySelectorAll('div, span');
        for (var i = 0; i < marks.length && !ribbon; i++) {
          if (marks[i].children.length) continue;
          var mark = (marks[i].textContent || '').trim();
          if (mark === 'Enrolled' || mark === 'Enrollment Required') ribbon = mark;
        }
        entries.push({
          key: stripIdentifiers(slug),
          title: clean(heading, 120),
          description: clean(root.querySelector(s.listDescription), 300),
          enrollment: ribbon,
        });
      });
      return entries;
    }

    function count(selector) {
      return selector ? document.querySelectorAll(selector).length : 0;
    }

    // The page kind by path prefix (ADR-0008, 2026-11-12 clarification); null for any other accepted path.
    function pageKind() {
      var path = location.pathname;
      if (s.activityPath && path.indexOf(s.activityPath) === 0) return 'activity';
      if (s.viewAllPath && path.indexOf(s.viewAllPath) === 0) return 'viewAll';
      if (s.rewardsPath && path.indexOf(s.rewardsPath) === 0) return 'rewards';
      return null;
    }

    // Titles and amounts of the trackers on screen; compared only, never posted.
    function fingerprint() {
      return Array.prototype.map.call(document.querySelectorAll(s.tracker), function (el) {
        return [s.trackerHeading, s.trackerSpent, s.trackerRemaining].map(function (part) {
          var found = el.querySelector(part);
          return found ? (found.textContent || '').trim() : '';
        }).join('/');
      }).join('|');
    }

    function atBottom() {
      return (window.pageYOffset || 0) + (window.innerHeight || 0) >= document.body.scrollHeight - 2;
    }

    // Rewards content shows a view-all or activity link; an activity page never shows an activity link.
    function markerHolds() {
      var activity = !!document.querySelector(s.activityLink);
      var viewAll = !!(s.viewAllLink && document.querySelector(s.viewAllLink));
      var listed = count(s.listLink);
      if (kind === 'rewards') return activity || viewAll;
      if (kind === 'activity') return !activity && (count(s.tracker) > 0 || listed > 0);
      return listed > 0 && (listedBefore === null || listed !== listedBefore);
    }

    // Count-only facts about this page for the app's diagnostics log: fixed words, booleans, and capped counts.
    function ready(reason) {
      return {
        kind: kind,
        trackers: Math.min(count(s.tracker), MAX_TRACKERS),
        listed: Math.min(count(s.listLink), MAX_LISTED),
        waitedMs: Math.min(Math.max(Date.now() - DOCUMENT_STARTED_AT, 0), MAX_WAITED_MS),
        bottom: atBottom(),
        activityLink: !!document.querySelector(s.activityLink),
        viewAllLink: !!(s.viewAllLink && document.querySelector(s.viewAllLink)),
        switched: viaSwitch || switchStartedAt !== null,
        reason: reason,
        expanded: expanded.length,
        bars: Math.min(progressBars(), MAX_BARS),
      };
    }

    // [next] is 'viewAll' when this Rewards page is about to open the card's view-all page.
    function postBenefits(current, reason, next) {
      var trackers = Array.prototype.slice.call(document.querySelectorAll(s.tracker));
      var message = {
        type: 'benefits',
        lastDigits: current,
        page: kind,
        trackers: trackers.slice(0, MAX_TRACKERS).map(readTracker),
        listed: kind === 'rewards' ? [] : readListed(),
        ready: ready(reason),
        next: next,
        nonce: config.nonce,
      };
      // A benefits page may link the card product's terms page; only its path is sent, and the app checks it.
      if (s.termsLink) {
        var termsLink = document.querySelector(s.termsLink);
        try {
          var termsUrl = termsLink ? new URL(termsLink.getAttribute('href'), location.href) : null;
          if (termsUrl && termsUrl.origin === location.origin) message.termsPath = termsUrl.pathname;
        } catch (e) { /* no terms path */ }
      }
      // The Rewards page's highlight titles only, so a finished tracker can be named without the view-all list.
      if (kind === 'rewards') {
        message.highlights = Array.prototype.map.call(document.querySelectorAll(s.listLink), function (link) {
          return clean(link.querySelector('h4'), 120);
        }).filter(Boolean).slice(0, MAX_HIGHLIGHTS);
      }
      finish(message);
    }

    function unreadable(why, reason) {
      finish({
        type: 'benefitsUnreadable',
        why: why,
        trackers: count(s.tracker),
        switcher: document.querySelector(s.selected) ? 1 : 0,
        ready: kind ? ready(reason) : undefined,
        nonce: config.nonce,
      });
    }

    // Takes over a note left by the run that pressed a link or a switcher option on this same document.
    function adopt(note) {
      if (!note || Date.now() - note.at > HANDOFF_MAX_AGE_MS || note.target !== (config.targetDigits || null)) return;
      viaSwitch = viaSwitch || note.switched;
      if (note.action === 'switch') {
        switchStartedAt = note.at;
        fingerprintBefore = note.fingerprint;
      }
      if (note.action === 'link') listedBefore = note.listed;
    }

    function leaveNote(action) {
      handoff = {
        action: action,
        target: config.targetDigits || null,
        fingerprint: fingerprint(),
        listed: count(s.listLink),
        switched: viaSwitch || action === 'switch',
        at: Date.now(),
      };
    }

    function tick() {
      if (done) return;
      if (hasVisiblePasswordField()) return finish({ type: 'login', nonce: config.nonce });
      var nowKind = pageKind();
      if (!nowKind) { kind = null; return unreadable('page', null); }
      if (nowKind !== kind) {
        // The address changed without a restart: treat it as a new page that this run's own note led to.
        kind = nowKind;
        startedAt = Date.now();
        cap = Math.min(KIND_CAP_MS[kind] || config.timeoutMs, config.timeoutMs);
        signature = null;
        expanded = [];
        var note = handoff;
        handoff = null;
        adopt(note);
      }
      // Sections load as the page scrolls (Amex marks them scroll-aware), so walk down the page while waiting.
      if (scrolledTo < document.body.scrollHeight) {
        scrolledTo += window.innerHeight || 800;
        window.scrollTo(0, scrolledTo);
      }
      var shape = count(s.tracker) + ':' + count(s.listLink) + ':' + document.body.scrollHeight;
      if (shape !== signature) { signature = shape; stableSince = Date.now(); }
      var steadyMs = Date.now() - stableSince;
      var current = selectedDigits();
      if (!current) return;
      if (!cardsSent) {
        if (!options().length) return openSwitcher();
        // A list still rendering would read short, so it counts only after two identical reads in a row that also
        // include the card the page shows.
        var read = readCards();
        var key = JSON.stringify(read.cards);
        if (key !== lastCards) { lastCards = key; return; }
        cardsSent = true;
        closeSwitcher();
        var includesCurrent = read.cards.some(function (card) { return card.lastDigits === current; });
        post({ type: 'cards', cards: read.cards, complete: read.complete && includesCurrent, nonce: config.nonce });
        return;
      }
      var target = config.targetDigits;
      if (target && current !== target && switchStartedAt === null) {
        if (!options().length) return openSwitcher();
        var option = options().filter(function (el) { return lastDigitsOf(el.querySelector(s.optionDigits)) === target; })[0];
        if (!option) return unreadable('noSuchCard', 'switchMismatch');
        leaveNote('switch');
        switchStartedAt = handoff.at;
        fingerprintBefore = handoff.fingerprint;
        option.click();
        return;
      }
      // Switch invariant: the selected card is the target and its trackers replaced the old card's. An emptied
      // tracker area is not ready; after the switch cap an empty steady area is an empty read, the old trackers a mismatch.
      if (switchStartedAt !== null) {
        var overSwitchCap = Date.now() - switchStartedAt > SWITCH_CAP_MS;
        if (current !== target) return overSwitchCap ? unreadable('switch', 'timeout') : undefined;
        var print = fingerprint();
        if (!print || print === fingerprintBefore) {
          if (!overSwitchCap) return;
          if (print) return unreadable('switch', 'switchMismatch');
          if (markerHolds() && atBottom() && steadyMs >= EMPTY_STABLE_MS) return postBenefits(current, 'cap');
          return;
        }
        switchStartedAt = null;
        viaSwitch = true;
        if (handoff && handoff.action === 'switch') handoff = null;
      }
      // Open every in-page "Show more" of the benefits before the page counts as settled. Each press restarts the
      // settle wait; the merchant-offer list (under an "offers" heading) is left as it is.
      var expander = config.expand !== false && Date.now() - startedAt <= cap ? nextExpander(expanded, shape, function (el) {
        return /offer/i.test(groupOf(el) || '');
      }) : null;
      if (expander) {
        expanded.push({ el: expander, shape: shape });
        signature = null;
        expander.click();
        return;
      }
      var overPageCap = Date.now() - startedAt > cap;
      var markers = markerHolds();
      if (kind === 'rewards') {
        var trackerCount = count(s.tracker);
        var settled = steadyMs >= (trackerCount ? BENEFITS_STABLE_MS : EMPTY_STABLE_MS) &&
          (trackerCount > 0 || document.readyState === 'complete');
        var isReady = markers && atBottom() && settled;
        if (!isReady && !overPageCap) return;
        var activity = document.querySelector(s.activityLink);
        if (activity && config.activityPage !== false && !followedActivity) {
          followedActivity = true;
          leaveNote('link');
          activity.click();
          return;
        }
        // A card without an activity page lists its benefits on its view-all page (ADR-0008, 2026-11-12 amendment):
        // post the trackers first, then open that page through the page's own link.
        var viewAll = s.viewAllLink && document.querySelector(s.viewAllLink);
        // A page that keeps growing below its trackers may never reach its bottom: at the cap, trackers already on
        // screen still lead to the view-all list, so the card's list is read too.
        var capWithTrackers = overPageCap && markers && trackerCount > 0;
        if ((isReady || capWithTrackers) && !activity && viewAll && config.viewAllPage !== false && !followedActivity) {
          leaveNote('link');
          postBenefits(current, isReady ? (trackerCount ? 'stable' : 'empty') : 'cap', 'viewAll');
          viewAll.click();
          return;
        }
        // A late lower section can reveal the activity link after the readiness cap. Wait within the app's
        // page budget rather than replace complete activity trackers with this page's partial set. Trackers that
        // have not appeared by the readiness cap get the same wait, since an empty set is believed only once settled.
        if (followedActivity || ((!markers || trackerCount === 0) && Date.now() - startedAt < Math.min(20000, config.timeoutMs))) return;
        return postBenefits(current, isReady ? (trackerCount ? 'stable' : 'empty') : 'cap');
      }
      if (markers && atBottom() && steadyMs >= BENEFITS_STABLE_MS) return postBenefits(current, 'stable');
      // At the cap only a page whose marker holds is read, so Rewards content is never stored as this page.
      if (overPageCap) return markers ? postBenefits(current, 'cap') : unreadable('timeout', 'timeout');
    }

    var kind = pageKind();
    var cap = Math.min(KIND_CAP_MS[kind] || config.timeoutMs, config.timeoutMs);
    var noteForThisRun = handoff;
    handoff = null;
    adopt(noteForThisRun);

    var timer = setInterval(function () {
      tick();
      // Rewards may still be waiting for its scroll-loaded links after its readiness cap.
      var timeout = kind === 'rewards' ? Math.min(20000, config.timeoutMs) : cap;
      if (!done && Date.now() - startedAt > timeout + 2 * BENEFITS_SCAN_MS) {
        // An empty Rewards region can keep growing below a confirmed card switch. Its existing Benefits list is
        // still readable; timeout readiness tells the native merger to preserve all unread tracker sections.
        var current = selectedDigits();
        var viewAll = s.viewAllLink && document.querySelector(s.viewAllLink);
        if (kind === 'rewards' && current && (!config.targetDigits || current === config.targetDigits) &&
            count(s.tracker) === 0 && !document.querySelector(s.activityLink) && viewAll &&
            config.viewAllPage !== false && !followedActivity) {
          leaveNote('link');
          postBenefits(current, 'timeout', 'viewAll');
          viewAll.click();
        } else unreadable('timeout', 'timeout');
      }
    }, BENEFITS_SCAN_MS);
    tick();
    return {
      nonce: config.nonce,
      stop: function () { finish(null); },
      command: function () {},
    };
  }

  // ---- Chase benefits read mode (ADR-0009) -----------------------------------------------------------------------
  // Follows the owner's path to the Benefits page (a card on the dashboard, then More, then Benefits), lists the cards
  // in the card-selector sheet, switches cards through that sheet, and reads one card's benefit rows and progress
  // trackers. Presses only those existing controls. Never reads input values, cookies, storage, or link addresses, and
  // strips identifier-like text. A selector control's id goes only to the app's bridge, which hashes it and never
  // stores or logs it.
  var CHASE_SCAN_MS = 400;
  var CHASE_STABLE_MS = 2000;
  var CHASE_STEP_CAP_MS = 15000;
  // The Benefits page loads its own content after the menu press; a slow load once took longer than one step allows.
  var CHASE_PAGE_CAP_MS = 25000;
  var CHASE_SWITCH_CAP_MS = 15000;
  // Match ChaseBenefitsReader.MAX_CARDS; bounded escaped selector payload stays below the bridge limit.
  var CHASE_MAX_CARDS = 128;
  var CHASE_MAX_GROUPS = 30;
  var CHASE_MAX_ROWS = 150;
  var CHASE_MAX_TRACKERS = 20;
  // Credit pages opened per card to read how much of each credit is used, and how long one may take to show.
  var CHASE_MAX_VISITS = 8;
  var CHASE_VISIT_CAP_MS = 6000;
  // A credit row whose status says it is fully used, so its page has nothing more to read. Every other credit's page
  // is opened, including one tagged "Activate", "Enroll" or "Locked": the page is only read, nothing on it is pressed
  // (ADR-0009, 2026-12-13).
  var CHASE_SKIP_TAG = /redeemed/i;
  var CHASE_CLICKABLE = 'a, button, [role=button], [role=link], [role=menuitem], [role=tab], mds-button, mds-link, ' +
    'mds-list-item, mds-tile, mds-navigation-bar-item';
  // A card ending as Chase shows it: "(...1234)", "...1234", or "ending in 1234".
  var CHASE_ENDING = /(?:\.{3}|Ã¢â‚¬Â¦|ending in\s*)\s*(\d{4,5})\b/i;
  // A card entry never names an action or a deposit account.
  var CHASE_ACTION = /\b(pay|payment|transfer|send|move|deposit|activate|enroll|redeem|lock|replace|text|call|email|code|checking|savings)\b/i;
  var CHASE_SHEET_CLICK_MS = 1500;
  var CHASE_CONTROL_ID = /^[A-Za-z0-9_:.\-]{1,256}$/;
  var CHASE_PAN = /(?:\d[_.:\-]*){12}\d/;
  // Survives the dashboard's single-page route changes on this document: the navigation step and switch in progress.
  var chaseNote = null;
  // How many credit pages the current card's read planned to open; a count for the app's log only.
  var chaseCreditsPlanned = 0;
  // Of those, the pages that opened and the visits given up without a steady gauge; counts for the log only.
  var chaseVisitsOpened = 0;
  var chaseVisitsMissed = 0;
  // Why credit rows got no visit (a status tag that rules one out, or no dollar amount) and why a visit gave up (its
  // page never showed, its page had no gauge, or the gauge never held still); counts for the log only.
  var chaseVisitFacts = { skipTag: 0, noAmount: 0, noPage: 0, noGauge: 0, unsteady: 0 };

  function chaseLabel(el) {
    var text = (el.textContent || '').replace(/\s+/g, ' ').trim();
    if (text && text.length <= 60) return text;
    var named = el.getAttribute && (el.getAttribute('accessible-text') || el.getAttribute('label') || el.getAttribute('text'));
    return named ? named.replace(/\s+/g, ' ').trim() : text;
  }

  // Every short label a control carries: its own text and the attributes Chase's components put their labels in.
  function chaseLabels(el) {
    var labels = [chaseLabel(el)];
    ['label', 'text', 'accessible-text', 'aria-label', 'navigational-accessible-description'].forEach(function (name) {
      var value = el.getAttribute && el.getAttribute(name);
      if (value) labels.push(value.replace(/\s+/g, ' ').trim());
    });
    return labels.filter(function (text) { return text && text.length <= 60; });
  }

  function startChaseBenefits(config) {
    var s = config.selectors || {};
    var done = false;
    var startedAt = Date.now();
    var cardsSent = !config.listCards;
    var lastCards = null;
    var cardsSince = 0;
    var signature = null;
    var stableSince = Date.now();
    // The expand controls pressed on the benefit list.
    var chaseExpanded = [];

    function finish(message) {
      if (done) return;
      done = true;
      clearInterval(timer);
      if (message) post(message);
    }

    function unreadable(why, step) {
      var message = { type: 'chaseUnreadable', why: why, step: step || null, nonce: config.nonce };
      if (step === 'more' || step === 'benefits') message.counts = navigationCounts(step);
      if (step === 'page') message.counts = pageCounts();
      finish(message);
    }

    // Counts only, for a Benefits page that did not show: open sheets, Benefits pages present, visible, and visible
    // elements whose test id mentions benefits.
    function pageCounts() {
      var pages = deepQuery(s.page);
      return [
        deepQuery('mds-bottom-sheet[open=true], [role=dialog]').filter(isVisible).length,
        pages.length,
        pages.filter(isVisible).length,
        deepQuery('[data-testid*=enefit]').filter(isVisible).length,
      ].map(function (n) { return Math.min(n, 999); }).join(',');
    }

    // Counts only, never page text, for a navigation step that found nothing to press: open sheets, visible list
    // items, then the step's label matches anywhere, visible, and found only through an attribute.
    function navigationCounts(step) {
      var re = new RegExp(step === 'more' ? s.moreLabel : s.benefitsLabel, 'i');
      var all = deepQuery('*');
      var matches = all.filter(function (el) { return chaseLabels(el).some(function (text) { return re.test(text); }); });
      return [
        deepQuery('mds-bottom-sheet[open=true], [role=dialog]').filter(isVisible).length,
        deepQuery('mds-list-item').filter(isVisible).length,
        matches.length,
        matches.filter(isVisible).length,
        matches.filter(function (el) { return !re.test(chaseLabel(el) || ''); }).length,
      ].map(function (n) { return Math.min(n, 999); }).join(',');
    }

    function one(selector) { return deepQuery(selector).filter(isVisible)[0] || null; }

    // The first visible control with a label matching [pattern] (an anchored, case-insensitive pattern), whether the
    // label is its own text or an attribute: a list item's own text can add a description line under its label.
    function control(pattern) {
      var re = new RegExp(pattern, 'i');
      var all = deepQuery(CHASE_CLICKABLE);
      for (var i = 0; i < all.length; i++) {
        if (!isVisible(all[i])) continue;
        if (chaseLabels(all[i]).some(function (text) { return re.test(text); })) return all[i];
      }
      return null;
    }

    // The first visible card entry on the dashboard: a control whose label shows a card ending and names no action,
    // outside any form or dialog (so never a payment, transfer, or verification-code choice). Innermost match wins.
    function cardEntry() {
      var all = deepQuery(CHASE_CLICKABLE).filter(function (el) {
        var text = (el.textContent || '').replace(/\s+/g, ' ');
        return text.length <= 200 && CHASE_ENDING.test(text) && !CHASE_ACTION.test(text) && isVisible(el) &&
          !el.closest('form, [role=dialog], [role=alertdialog]');
      });
      for (var i = 0; i < all.length; i++) {
        var inner = all.some(function (other) { return other !== all[i] && all[i].contains(other); });
        if (!inner) return all[i];
      }
      return null;
    }

    // Anything that asks the owner for input other than the card-selector sheet: an entry field, or choices such as
    // where to send a verification code. The read never answers these; it stops as signed out.
    function needsOwner() {
      var codeFields = deepQuery('[autocomplete="one-time-code"], input[type=tel], input[type=number], mds-text-input[type=tel]');
      if (codeFields.some(isVisible)) return true;
      var sheet = one(s.sheet);
      return deepQuery('input[type=radio]').some(function (radio) {
        return isVisible(radio) && !(sheet && sheet.contains(radio));
      });
    }

    // A fingerprint of where the page is: its address and the labels of its visible controls.
    function where() {
      var labels = deepQuery(CHASE_CLICKABLE).filter(isVisible).slice(0, 80).map(chaseLabel).join('|');
      return location.href.length + ':' + location.hash + ':' + labels.length + ':' + labels.slice(0, 400);
    }

    function sheetOptions() {
      var sheet = one(s.sheet);
      return sheet ? Array.prototype.slice.call(sheet.querySelectorAll(s.sheetOption)) : [];
    }

    function readCards() {
      var options = sheetOptions();
      var cards = [];
      var complete = options.length > 0 && options.length <= CHASE_MAX_CARDS;
      options.slice(0, CHASE_MAX_CARDS).forEach(function (li) {
        var radio = li.querySelector('input[type=radio]');
        var id = radio && radio.id;
        var text = (li.textContent || '').replace(/\s+/g, ' ').trim();
        var ending = CHASE_ENDING.exec(text) || /(\d{4,5})\D*$/.exec(text);
        if (!radio || !id || !CHASE_CONTROL_ID.test(id) || CHASE_PAN.test(id)) { complete = false; return; }
        var bare = ending ? text.replace(ending[0], '') : text;
        var name = stripIdentifiers(bare.replace(/\(\s*\)/g, '').replace(/\s+/g, ' ').trim()).slice(0, 80);
        if (!name) { complete = false; return; }
        cards.push({ control: id, name: name, lastDigits: ending ? ending[1] : null, selected: !!radio.checked });
      });
      var selected = cards.filter(function (card) { return card.selected; }).length;
      return { cards: cards, complete: complete && selected === 1 };
    }

    // The selector button is pressed at most once per CHASE_SHEET_CLICK_MS, so an animating sheet is never toggled back.
    var lastSheetClick = 0;
    function pressSelector() {
      var button = one(s.selectorButton);
      if (!button || Date.now() - lastSheetClick < CHASE_SHEET_CLICK_MS) return;
      lastSheetClick = Date.now();
      button.click();
    }

    function openSheet() {
      if (!sheetOptions().length) pressSelector();
    }

    function closeSheet() {
      if (!sheetOptions().length) return;
      var sheet = one(s.sheet);
      var escape = new KeyboardEvent('keydown', { key: 'Escape', bubbles: true });
      (sheet || document).dispatchEvent(escape);
      if (sheetOptions().length) pressSelector();
    }

    function rowsSignature() {
      return deepQuery(s.group).length + ':' + deepQuery(s.row).length + ':' + deepQuery(s.tracker).length;
    }

    function busy() {
      var page = one(s.page);
      return !page || !!page.querySelector('[aria-busy=true]');
    }

    // Chase shows a row's amount and its note as separate lines ("$500", "Up to $250 per transaction"): keep them apart.
    function valueText(el) {
      if (!el) return null;
      var parts = Array.prototype.map.call(el.children, function (part) { return clean(part, 60); }).filter(Boolean);
      var text = parts.length ? parts.join(' - ') : clean(el, 60);
      return text ? text.slice(0, 60) : null;
    }

    function readGroups() {
      var groups = [];
      var rows = 0;
      deepQuery(s.group).slice(0, CHASE_MAX_GROUPS).forEach(function (list) {
        var holder = list.parentElement && list.parentElement.parentElement;
        var heading = holder ? holder.querySelector('h2') : null;
        var items = [];
        Array.prototype.slice.call(list.querySelectorAll(s.row)).forEach(function (row) {
          if (rows >= CHASE_MAX_ROWS) return;
          var title = clean(row.querySelector(s.rowTitle), 120);
          if (!title) return;
          rows++;
          var item = { title: title, tag: clean(row.querySelector(s.rowTag), 40), value: valueText(row.querySelector(s.rowValue)) };
          var used = chaseNote && chaseNote.usage && chaseNote.usage[title];
          if (used) item.usage = used;
          items.push(item);
        });
        groups.push({ title: clean(heading, 80), rows: items });
      });
      return groups;
    }

    function number(el, names) {
      for (var i = 0; i < names.length; i++) {
        var raw = el.getAttribute(names[i]);
        var value = raw === null ? NaN : parseFloat(raw);
        if (isFinite(value) && value >= 0 && value < 1e9) return value;
      }
      return null;
    }

    function readTrackers() {
      return deepQuery(s.tracker).slice(0, CHASE_MAX_TRACKERS).map(function (bar) {
        // Only the tracker's own link or its immediate parent, so unrelated page text (card names, endings) stays out.
        var holder = bar.closest('a') || bar.parentElement || bar;
        var text = clean(holder, 300);
        // Chase's gauge states its amounts only in its accessible text ("$X received of $Y") and its fill as a percentage.
        var label = stripIdentifiers((bar.getAttribute('accessible-text') || '').replace(/\s+/g, ' ').trim()).slice(0, 120);
        var tracker = {
          text: text ? text.replace(CHASE_ENDING, '').replace(/\s+/g, ' ').trim() || null : null,
          value: number(bar, ['value', 'aria-valuenow', 'progress', 'progress-percentage']),
          max: number(bar, ['max', 'aria-valuemax']) || (bar.hasAttribute('progress-percentage') ? 100 : null),
        };
        if (label) tracker.label = label.replace(CHASE_ENDING, '').trim();
        // The tile's own heading names the tracker; Chase repeats it for screen readers, so the first copy is enough.
        var heading = holder.querySelector('[role=heading]');
        var named = heading ? clean(heading.querySelector('span span') || heading, 120) : null;
        if (named) tracker.title = named.replace(CHASE_ENDING, '').trim();
        return tracker;
      });
    }

    function postRead(controlId, reason) {
      // More than the caps allow would be a silent partial list: report it so the card keeps its stored benefits.
      if (deepQuery(s.group).length > CHASE_MAX_GROUPS || deepQuery(s.row).length > CHASE_MAX_ROWS ||
          deepQuery(s.tracker).length > CHASE_MAX_TRACKERS) return unreadable('overflow', 'page');
      // How many panels hold those blocks, for the log only: above 1 could mean another card's terms are in the page.
      var termsPanels = [];
      if (s.terms) deepQuery(s.terms).slice(0, MAX_TERMS_HEADINGS).forEach(function (block) {
        var panel = block.closest('[data-testid=slideIn]'); // null, counted once, for blocks outside any panel
        if (termsPanels.indexOf(panel) < 0) termsPanels.push(panel);
        var head = block.querySelector('h3');
        var rest = Array.prototype.filter.call(block.childNodes, function (node) {
          return node !== head && !(head && node.nodeType === 1 && node.contains(head));
        });
        postTerms(titleWithoutNotes(head), termsText(rest), config.nonce);
      });
      finish({
        type: 'chaseBenefits',
        control: controlId,
        groups: readGroups(),
        trackers: readTrackers(),
        ready: { groups: deepQuery(s.group).length, rows: Math.min(deepQuery(s.row).length, CHASE_MAX_ROWS),
                 trackers: Math.min(deepQuery(s.tracker).length, CHASE_MAX_TRACKERS), reason: reason,
                 credits: chaseCreditsPlanned, used: chaseNote && chaseNote.usage ? Object.keys(chaseNote.usage).length : 0,
                 opened: chaseVisitsOpened, missed: chaseVisitsMissed, expanded: chaseExpanded.length,
                 skipTag: chaseVisitFacts.skipTag, noAmount: chaseVisitFacts.noAmount, noPage: chaseVisitFacts.noPage,
                 noGauge: chaseVisitFacts.noGauge, unsteady: chaseVisitFacts.unsteady,
                 termsPanels: termsPanels.length },
        nonce: config.nonce,
      });
      chaseCreditsPlanned = 0;
      chaseVisitsOpened = 0;
      chaseVisitsMissed = 0;
      chaseVisitFacts = { skipTag: 0, noAmount: 0, noPage: 0, noGauge: 0, unsteady: 0 };
    }

    // ---- Credit pages ----
    // Chase states how much of a credit is used only on the credit's own page: a gauge with "$X/$Y" beside it. For each
    // credit row with an amount and no status that rules it out, the read opens that page, reads the gauge's text,
    // percentage and status, and goes back. Only the row itself is pressed, never a button on the credit's page.
    // The plan lives in chaseNote, so it survives the page's route changes.

    function creditTitles() {
      var titles = [];
      deepQuery(s.creditGroup).forEach(function (list) {
        Array.prototype.forEach.call(list.querySelectorAll(s.row), function (row) {
          var title = clean(row.querySelector(s.rowTitle), 120);
          var tag = clean(row.querySelector(s.rowTag), 40) || '';
          var value = valueText(row.querySelector(s.rowValue)) || '';
          if (!title) return;
          if (CHASE_SKIP_TAG.test(tag)) { chaseVisitFacts.skipTag++; return; }
          if (!/\$\s?\d/.test(title + ' ' + value)) { chaseVisitFacts.noAmount++; return; }
          if (titles.indexOf(title) < 0) titles.push(title);
        });
      });
      return titles.slice(0, CHASE_MAX_VISITS);
    }

    function rowByTitle(title) {
      return deepQuery(s.row).filter(function (row) {
        return isVisible(row) && clean(row.querySelector(s.rowTitle), 120) === title;
      })[0] || null;
    }

    function readUsage(tile) {
      var box = tile.querySelector(s.creditTracker);
      // Without its tracker box, the gauge is looked for anywhere in the credit's tile, then on the page when the
      // page shows exactly one bar, so a bar can never be taken from another credit (ADR-0009, 2026-12-13).
      var scope = box || tile;
      var bar = scope.querySelector('mds-progress-bar');
      if (!box && !bar) {
        var bars = deepQuery('mds-progress-bar').filter(isVisible);
        if (bars.length === 1) bar = bars[0];
      }
      // "$120/$300" reads as one long token to the identifier filter, so the two amounts are taken as they are.
      var raw = (scope.textContent || '').replace(/\s+/g, ' ');
      var amounts = /\$\s?\d[\d,]*(?:\.\d{2})?\s*\/\s*\$\s?\d[\d,]*(?:\.\d{2})?/.exec(raw);
      var usage = {
        text: amounts ? amounts[0] : box ? clean(box, 60) : null,
        percent: bar ? number(bar, ['progress-percentage', 'value']) : null,
        status: clean(tile.querySelector(s.creditStatus), 40),
      };
      return usage.text || usage.percent !== null || usage.status ? usage : null;
    }

    // Starts the visits for the card on screen; false when it has none to make.
    function startVisits(selectedControl) {
      var queue = creditTitles();
      chaseCreditsPlanned = queue.length;
      if (!queue.length) return false;
      chaseNote = { step: 'visit', at: Date.now(), selected: selectedControl, queue: queue, current: null, usage: {} };
      visit();
      return true;
    }

    function endVisits() {
      var v = chaseNote;
      chaseNote = { step: 'read', at: Date.now(), selected: v.selected, usage: v.usage };
      // Settle the list again before it is read.
      signature = null;
    }

    function visit() {
      var v = chaseNote;
      var now = Date.now();
      var tile = deepQuery(s.creditDetail).filter(isVisible)[0] || null;
      var list = one(s.page);
      // Leave enough of this run's time to read the list once back on it.
      if (now - startedAt > config.timeoutMs - 4 * CHASE_STABLE_MS) {
        if (tile || !list) history.back();
        return endVisits();
      }
      if (v.current === null) {
        if (tile || !list || busy()) {
          if (now - v.at > CHASE_VISIT_CAP_MS) endVisits();
          return;
        }
        var title = v.queue.shift();
        if (!title) return endVisits();
        var row = rowByTitle(title);
        if (!row) {
          // Back on a list drawn collapsed again: open it, then look for the row once more.
          v.queue.unshift(title);
          var expander = nextExpander(chaseExpanded, rowsSignature());
          if (expander) {
            chaseExpanded.push({ el: expander, shape: rowsSignature() });
            press(expander);
          } else if (now - v.at > CHASE_VISIT_CAP_MS) {
            v.queue.shift();
            v.at = now;
            chaseVisitsMissed++;
          }
          return;
        }
        chaseNote = { step: 'visit', at: now, selected: v.selected, queue: v.queue, current: title, usage: v.usage, read: null };
        press(row);
        return;
      }
      if (tile) {
        if (!v.opened) { v.opened = true; chaseVisitsOpened++; }
        // The credit's page: read once its gauge text holds still for one scan.
        var usage = readUsage(tile);
        var key = JSON.stringify(usage);
        if (usage && key === v.read) {
          v.usage[v.current] = usage;
          chaseNote = { step: 'visit', at: now, selected: v.selected, queue: v.queue, current: null, usage: v.usage };
          history.back();
          return;
        }
        v.read = key;
        if (now - v.at <= CHASE_VISIT_CAP_MS) return;
      } else if (now - v.at <= CHASE_VISIT_CAP_MS) {
        return;
      }
      // The credit's page did not show, or never held still: go on without it.
      chaseVisitsMissed++;
      if (!tile) chaseVisitFacts.noPage++;
      else if (!readUsage(tile)) chaseVisitFacts.noGauge++;
      else chaseVisitFacts.unsteady++;
      chaseNote = { step: 'visit', at: now, selected: v.selected, queue: v.queue, current: null, usage: v.usage };
      if (tile || !list) history.back();
    }

    // The home page's own grouping of cards: Chase lists personal cards under a "Personal" heading and business cards
    // under the business's name. Walks group headings and card entries in page order; reports each card ending with
    // true when its group is not Personal. Never sends a heading, so a business name stays on the page.
    function homeGroups() {
      if (!s.homeGroup) return [];
      var kinds = [];
      var business = null;
      deepQuery(s.homeGroup + ', ' + CHASE_CLICKABLE).forEach(function (el) {
        if (el.matches(s.homeGroup)) {
          var heading = firstText(el);
          business = heading ? !/^personal\b/i.test(heading) : null;
          return;
        }
        if (business === null || !isVisible(el)) return;
        var text = (el.textContent || '').replace(/\s+/g, ' ');
        var ending = text.length <= 200 && !CHASE_ACTION.test(text) ? CHASE_ENDING.exec(text) : null;
        if (!ending || kinds.some(function (kind) { return kind.digits === ending[1]; })) return;
        kinds.push({ digits: ending[1], business: business });
      });
      return kinds.slice(0, CHASE_MAX_CARDS);
    }

    // The first short text inside [el], read only to compare with "Personal".
    function firstText(el) {
      var walker = document.createTreeWalker(el, NodeFilter.SHOW_TEXT);
      for (var node = walker.nextNode(); node; node = walker.nextNode()) {
        var text = node.nodeValue.replace(/\s+/g, ' ').trim();
        if (text) return text.length <= 60 ? text : null;
      }
      return null;
    }

    // How many visible controls a step could press; for 'page', whether the Benefits page shows.
    function shown(step) {
      if (step === 'page') return deepQuery(s.page).filter(isVisible).length;
      if (step === 'card') return 0;
      var re = new RegExp(step === 'more' ? s.moreLabel : s.benefitsLabel, 'i');
      return deepQuery(CHASE_CLICKABLE).filter(function (el) {
        return isVisible(el) && chaseLabels(el).some(function (text) { return re.test(text); });
      }).length;
    }

    // Chase's components draw their real button inside a shadow root and react only to it, so press that one.
    function press(el) {
      var inner = el.shadowRoot && el.shadowRoot.querySelector('button, a[href], [role=button], [role=link], [role=menuitem]');
      (inner || el).click();
    }

    // One step per call. Each step's press is followed by a visible change before the next step looks for its
    // control, so it never acts on the page it just left: a new address or set of visible controls, or more visible
    // controls for the next step, as when a bottom sheet opens in place below many unchanged controls.
    function navigate() {
      if (!chaseNote || chaseNote.step === 'read') chaseNote = { step: 'card', at: Date.now(), from: null };
      var step = chaseNote.step;
      var overStep = Date.now() - chaseNote.at > (step === 'page' ? CHASE_PAGE_CAP_MS : CHASE_STEP_CAP_MS);
      if (chaseNote.from !== null && where() === chaseNote.from && shown(step) <= chaseNote.seen) {
        return overStep ? unreadable('navigation', step) : undefined;
      }
      var next = { card: 'more', more: 'benefits', benefits: 'page' }[step];
      if (!next) return overStep ? unreadable('navigation', 'page') : undefined;
      var target = step === 'card' ? cardEntry() : control(step === 'more' ? s.moreLabel : s.benefitsLabel);
      if (!target) return overStep ? unreadable('noControl', step) : undefined;
      if (step === 'card') {
        var kinds = homeGroups();
        if (kinds.length) post({ type: 'chaseKinds', kinds: kinds, nonce: config.nonce });
      }
      chaseNote = { step: next, at: Date.now(), from: where(), seen: shown(next) };
      press(target);
    }

    function tick() {
      if (done) return;
      if (hasVisiblePasswordField() || needsOwner()) return finish({ type: 'login', nonce: config.nonce });
      if (chaseNote && chaseNote.step === 'visit') return visit();
      if (!one(s.page)) return navigate();
      if (chaseNote && chaseNote.step !== 'read' && chaseNote.step !== 'switch') chaseNote = { step: 'read', at: Date.now() };
      if (!cardsSent) {
        if (!sheetOptions().length) return openSheet();
        var read = readCards();
        var key = JSON.stringify(read);
        if (key !== lastCards) { lastCards = key; cardsSince = Date.now(); return; }
        // A sheet that renders its options in batches must stay unchanged for the stability window before its list
        // counts as complete, since a complete list can remove cards.
        if (Date.now() - cardsSince < CHASE_STABLE_MS) return;
        cardsSent = true;
        var current = read.cards.filter(function (card) { return card.selected; })[0];
        chaseNote = { step: 'read', at: Date.now(), selected: current ? current.control : null };
        closeSheet();
        post({ type: 'chaseCards', cards: read.cards, complete: read.complete, nonce: config.nonce });
        return;
      }

      // Card inventory does not need to scan the benefit rows while the selector loads.
      var shape = rowsSignature();
      if (shape !== signature) { signature = shape; stableSince = Date.now(); }
      var steady = Date.now() - stableSince >= CHASE_STABLE_MS && !busy();
      var target = config.targetControl || null;
      if (target && (!chaseNote || chaseNote.selected !== target)) {
        if (chaseNote && chaseNote.step === 'switch' && chaseNote.target === target) {
          var overSwitch = Date.now() - chaseNote.at > CHASE_SWITCH_CAP_MS;
          var changed = shape !== chaseNote.before;
          if (sheetOptions().length && !overSwitch) return;
          if (changed && steady) { chaseNote = { step: 'read', at: Date.now(), selected: target }; return; }
          if (!overSwitch) return;
          // Equal-looking cards may keep the same structure: confirm the switch in the sheet itself.
          if (!sheetOptions().length) return openSheet();
          var confirm = sheetOptions().filter(function (li) { var r = li.querySelector('input[type=radio]'); return r && r.id === target && r.checked; });
          closeSheet();
          if (!confirm.length) return unreadable('switch', null);
          chaseNote = { step: 'read', at: Date.now(), selected: target };
          return;
        }
        if (!sheetOptions().length) return openSheet();
        var option = sheetOptions().filter(function (li) { var r = li.querySelector('input[type=radio]'); return r && r.id === target; })[0];
        if (!option) { closeSheet(); return unreadable('noSuchCard', null); }
        var radio = option.querySelector('input[type=radio]');
        if (radio.checked) { closeSheet(); chaseNote = { step: 'read', at: Date.now(), selected: target }; return; }
        chaseNote = { step: 'switch', at: Date.now(), target: target, before: shape };
        (option.querySelector('label') || radio).click();
        return;
      }

      var selectedControl = chaseNote && chaseNote.selected;
      if (!selectedControl) {
        // A page reached without a card list or a target: learn the selected card from the sheet before reading.
        if (!sheetOptions().length) return openSheet();
        var picked = readCards().cards.filter(function (card) { return card.selected; })[0];
        closeSheet();
        if (!picked) return unreadable('structure', null);
        chaseNote = { step: 'read', at: Date.now(), selected: picked.control };
        return;
      }
      if (sheetOptions().length) return closeSheet();
      // Open every in-page "Show more" of the benefit list before it counts as settled (ADR-0008, 2026-12-13).
      // The list can draw itself collapsed again after a credit visit, so this also runs after the visits.
      var expander = Date.now() - startedAt <= config.timeoutMs - 4 * CHASE_STABLE_MS
        ? nextExpander(chaseExpanded, shape) : null;
      if (expander) {
        chaseExpanded.push({ el: expander, shape: shape });
        signature = null;
        press(expander);
        return;
      }
      if (steady && deepQuery(s.group).length > 0) {
        if (!chaseNote.usage && startVisits(selectedControl)) return;
        return postRead(selectedControl, 'stable');
      }
      if (Date.now() - startedAt > config.timeoutMs) {
        return deepQuery(s.group).length > 0 && !busy() ? postRead(selectedControl, 'cap') : unreadable('timeout', null);
      }
    }

    var timer = setInterval(function () {
      tick();
      if (!done && Date.now() - startedAt > config.timeoutMs + 2 * CHASE_SCAN_MS) unreadable('timeout', null);
    }, CHASE_SCAN_MS);
    tick();
    return {
      nonce: config.nonce,
      stop: function () { finish(null); },
      command: function () {},
    };
  }

  bridge.onmessage = function (event) {
    var config;
    try {
      config = JSON.parse(event.data);
    } catch (e) {
      return;
    }
    if (config && typeof config.command === 'string') {
      if (run && config.nonce === run.nonce) run.command(config);
      return;
    }
    if (config && config.mode === 'benefits' && typeof config.nonce === 'string' && config.selectors) {
      if (run) run.stop();
      run = startBenefits(config);
      return;
    }
    if (config && config.mode === 'benefitTerms' && typeof config.nonce === 'string' && config.selectors) {
      if (run) run.stop();
      run = startBenefitTerms(config);
      return;
    }
    if (config && config.mode === 'chaseBenefits' && typeof config.nonce === 'string' && config.selectors) {
      if (run) run.stop();
      run = startChaseBenefits(config);
      return;
    }
    if (!config || typeof config.expression !== 'string' || typeof config.nonce !== 'string') return;
    if (run) run.stop();
    run = start(config);
  };

  function announce() {
    if (run) run.stop();
    run = null;
    post({ type: 'ready' });
  }

  var pushState = history.pushState;
  history.pushState = function () {
    var result = pushState.apply(this, arguments);
    announce();
    return result;
  };
  window.addEventListener('popstate', announce);
  announce();
})();
