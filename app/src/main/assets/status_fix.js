/*
 * إصلاح شاشة "تم تسجيل الدخول" في صفحة الهوت سبوت.
 *
 * سبب المشكلة: صفحة index.html تطلب /status?var=callBack وتتوقع JSON،
 * لكن status.html في الحزمة يرد صفحة HTML، فيفشل JSON.parse ولا تُملأ الخانات.
 * كما أن خانة رقم الكرت في القالب تنقصها id="username".
 *
 * هذا الملف يُحقن داخل الصفحة (نفس أصل 192.168.0.1) فيقرأ:
 *   - /mydata  -> "$(remain-bytes-total),$(session-time-left)"
 *   - /status  -> صفحة الحالة (اسم الكرت + الاستهلاك)
 *   - /status?var=callBack -> JSON إن كانت النسخة المرفوعة على الراوتر مُصلحة
 * ثم يعبّئ الخانات بصيغة عربية صحيحة.
 */
(function () {
    'use strict';

    /* ---------- إخفاء زر «حمل التطبيق / للتحميل اضغط هنا» داخل التطبيق فقط ----------
     * يبقى الزر ظاهراً للمتصفحات العادية على الراوتر.
     * أي <a> يشير إلى mediafire.com أو يحتوي على AylaSoft → نخفي الـ div الأب المباشر.
     */
    (function hideAppDownload() {
        if (window.__aylaHideDownload) {
            return;
        }
        window.__aylaHideDownload = true;

        function hasAylaSoft(value) {
            var v = (value || '').toLowerCase();
            return v.indexOf('aylasoft') !== -1 || v.indexOf('ayla soft') !== -1;
        }

        function matches(anchor) {
            var href = anchor.getAttribute('href') || '';
            var text = anchor.textContent || '';
            if (href.toLowerCase().indexOf('mediafire.com') !== -1) {
                return true;
            }
            return hasAylaSoft(href) || hasAylaSoft(text);
        }

        function hide() {
            var anchors;
            try {
                anchors = document.querySelectorAll('a');
            } catch (e) {
                return;
            }
            for (var i = 0; i < anchors.length; i++) {
                var a = anchors[i];
                if (!matches(a)) {
                    continue;
                }
                var box = a.parentElement;
                if (box && box.tagName === 'DIV') {
                    box.style.display = 'none';
                } else {
                    a.style.display = 'none';
                }
            }
        }

        var scheduled = false;
        function scheduleHide() {
            if (scheduled) {
                return;
            }
            scheduled = true;
            setTimeout(function () {
                scheduled = false;
                hide();
            }, 150);
        }

        if (document.readyState === 'loading') {
            document.addEventListener('DOMContentLoaded', hide);
        }
        hide();

        // مراقبة خفيفة لأي تحديث للصفحة دون إعادة تحميل (مثل تحديث حالة الدخول)
        if (window.MutationObserver) {
            try {
                var target = document.documentElement || document.body || document;
                if (target) {
                    var observer = new MutationObserver(scheduleHide);
                    observer.observe(target, { childList: true, subtree: true });
                }
            } catch (e) {
                // تجاهل
            }
        }
    })();

    /* ---------- 0) الشريط السفلي: إزالة «تصميم : MikroTechnique / @Eiyuu8» ---------- */
    (function fixFooter() {
        if (window.__aylaFooterFix) {
            return;
        }
        window.__aylaFooterFix = true;

        function replace() {
            var nodes = document.querySelectorAll('h5, h6');
            for (var i = 0; i < nodes.length; i++) {
                var text = nodes[i].textContent || '';
                if (/MikroTechnique|ميكرو|Eiyuu/i.test(text)) {
                    var box = nodes[i].parentElement;
                    if (box) {
                        box.style.color = 'rgba(255,255,255,0.55)';
                        box.innerHTML = '<h5 style="margin:0;font-size:13px;font-weight:600;color:rgba(255,255,255,0.55)">تصميم: Dr Ahmed Shawky</h5>';
                    }
                    return true;
                }
            }
            return false;
        }

        if (replace()) {
            return;
        }
        // النص يُكتب عبر document.write في main.min.js بعد التحميل — ننتظر ظهوره
        var tries = 0;
        var timer = setInterval(function () {
            tries += 1;
            if (replace() || tries > 50) {
                clearInterval(timer);
            }
        }, 100);
    })();

    var statusEl = document.getElementById('status');
    if (!statusEl) {
        // الصفحة لم تكتمل بعد — سيُعاد الحقن مرة أخرى عند اكتمال التحميل
        return;
    }

    if (window.__aylaStatusFix) {
        return;
    }
    window.__aylaStatusFix = true;

    /* ---------- 1) إضافة id لخانة رقم الكرت (ناقص في القالب الأصلي) ---------- */
    (function fixUsernameId() {
        var rows = statusEl.querySelectorAll('.data');
        if (!rows.length) {
            return;
        }
        var spans = rows[0].querySelectorAll('span');
        if (spans.length >= 2 && !spans[1].id) {
            spans[1].id = 'username';
        }
    })();

    /* ---------- 2) منسّقات عربية (بدل دوال الصفحة التي تفشل مع صيغة 1d02:03:04) ---------- */
    function trimNumber(x) {
        return (Math.round(x * 100) / 100).toString();
    }

    function fmtBytes(value) {
        var n = Number(value);
        if (!isFinite(n) || n < 0 || value === '' || value === null || value === undefined) {
            return '';
        }
        if (n === 0) {
            return '0';
        }
        if (n >= 1073741824) {
            return trimNumber(n / 1073741824) + ' جيجا';
        }
        if (n >= 1048576) {
            return trimNumber(n / 1048576) + ' ميجا';
        }
        if (n >= 1024) {
            return Math.round(n / 1024) + ' كيلو';
        }
        return Math.round(n) + ' بايت';
    }

    function fmtTime(value) {
        if (value === null || value === undefined) {
            return '';
        }
        var v = String(value).trim();
        if (!v) {
            return '';
        }

        var d = 0, h = 0, m = 0, s = 0, found = false;

        var days = v.match(/(\d+)\s*d/i);
        if (days) { d = parseInt(days[1], 10); found = true; }

        var clock = v.match(/(\d+):(\d+)(?::(\d+))?/);
        if (clock) {
            h = parseInt(clock[1], 10);
            m = parseInt(clock[2], 10);
            s = clock[3] ? parseInt(clock[3], 10) : 0;
            found = true;
        } else {
            var hh = v.match(/(\d+)\s*h/i);
            var mm = v.match(/(\d+)\s*m/i);
            var ss = v.match(/(\d+)\s*s/i);
            if (hh) { h = parseInt(hh[1], 10); found = true; }
            if (mm) { m = parseInt(mm[1], 10); found = true; }
            if (ss) { s = parseInt(ss[1], 10); found = true; }
        }

        if (!found) {
            return v;
        }

        m += Math.floor(s / 60);
        s = s % 60;
        h += Math.floor(m / 60);
        m = m % 60;

        function unit(n, one, two, few) {
            if (n === 1) { return one; }
            if (n === 2) { return two; }
            if (n >= 3 && n <= 10) { return n + ' ' + few; }
            return n + ' ' + one;
        }

        var parts = [];
        if (d) { parts.push(unit(d, 'يوم', 'يومان', 'أيام')); }
        if (h) { parts.push(unit(h, 'ساعة', 'ساعتان', 'ساعات')); }
        if (m) { parts.push(unit(m, 'دقيقة', 'دقيقتان', 'دقائق')); }
        if (!d && !h && s) { parts.push(unit(s, 'ثانية', 'ثانيتان', 'ثوانٍ')); }
        return parts.length ? parts.join(' و ') : '0';
    }

    window.toArabicBytes = fmtBytes;
    window.toArabicTime = fmtTime;

    /* ---------- 3) أدوات ---------- */
    function setText(id, text) {
        if (!text) {
            return;
        }
        var el = document.getElementById(id);
        if (el) {
            el.textContent = text;
        }
    }

    function panelVisible() {
        var el = document.getElementById('status');
        if (!el) {
            return false;
        }
        if (el.style.display === 'none') {
            return false;
        }
        return el.classList.contains('active') || el.style.display === 'block';
    }

    function fetchText(url) {
        return fetch(url + (url.indexOf('?') === -1 ? '?' : '&') + '_=' + Date.now(), {
            cache: 'no-store',
            credentials: 'same-origin'
        }).then(function (response) {
            return response.ok ? response.text() : null;
        }).catch(function () {
            return null;
        });
    }

    /* "1.25 MiB" -> bytes */
    function parseNiceBytes(text) {
        if (!text) {
            return null;
        }
        var m = String(text).trim().match(/^([\d.]+)\s*([KMG]?i?B)$/i);
        if (!m) {
            return null;
        }
        var value = parseFloat(m[1]);
        var unit = m[2].toUpperCase().charAt(0);
        var mult = unit === 'K' ? 1024 : unit === 'M' ? 1048576 : unit === 'G' ? 1073741824 : 1;
        return value * mult;
    }

    /* ---------- 4) جلب البيانات وتعبئة الخانات ---------- */
    var lastRun = 0;
    var running = false;

    function refresh(force) {
        if (running) {
            return;
        }
        if (!force && Date.now() - lastRun < 4000) {
            return;
        }
        if (!panelVisible()) {
            return;
        }
        running = true;
        lastRun = Date.now();

        var requests = [
            fetchText('/mydata'),
            fetchText('/status?var=callBack'),
            fetchText('/status')
        ];

        Promise.all(requests).then(function (results) {
            var mydata = results[0];
            var json = null;
            var html = results[2];

            if (mydata && !/^\s*\d*\s*,/.test(mydata)) {
                mydata = null;
            }
            if (!mydata) {
                // بديل: بعض الراوترات لا تخدم /mydata بدون الامتداد
                fetchText('/mydata.html').then(function (alt) {
                    try {
                        if (alt && /^\s*\d*\s*,/.test(alt)) {
                            applyData(alt, null, html);
                        } else {
                            applyData(null, parseJson(results[1]), html);
                        }
                    } finally {
                        running = false;
                    }
                });
                return;
            }
            if (results[1]) {
                json = parseJson(results[1]);
            }
            applyData(mydata, json, html);
            running = false;
        }).catch(function () {
            running = false;
        });
    }

    function parseJson(text) {
        if (!text || text.charAt(0) !== '{') {
            return null;
        }
        try {
            return JSON.parse(text);
        } catch (e) {
            return null;
        }
    }

    function applyData(mydata, json, html) {
        /* أ) الرصيد والوقت */
        if (mydata) {
            var parts = mydata.trim().split(',');
            var remain = (parts[0] || '').trim();
            var left = (parts[1] || '').trim();
            if (/^\d+$/.test(remain)) {
                setText('remain_bytes_total', fmtBytes(remain));
            } else if (remain === '') {
                setText('remain_bytes_total', 'غير محدود');
            }
            if (/[\d]/.test(left) && /[d:hms]/i.test(left)) {
                setText('session_time_left', fmtTime(left));
            }
        } else if (json) {
            if (json.remain_bytes_total) {
                setText('remain_bytes_total', fmtBytes(json.remain_bytes_total));
            }
            if (json.session_time_left) {
                setText('session_time_left', fmtTime(json.session_time_left));
            }
        }

        /* ب) البيانات الجاهزة من JSON (بعد إصلاح status.html على الراوتر) */
        if (json) {
            if (json.username) {
                setText('username', json.username);
            }
            if (json.bytes_in) {
                setText('bytes_in', fmtBytes(json.bytes_in));
            }
        }

        /* ج) الاستهلاك واسم الكرت من صفحة /status */
        if (html) {
            var doc = new DOMParser().parseFromString(html, 'text/html');
            var cells = doc.querySelectorAll('td');

            for (var i = 0; i < cells.length; i++) {
                var label = (cells[i].textContent || '').trim();
                var value = cells[i + 1] ? (cells[i + 1].textContent || '').trim() : '';
                if (!value) {
                    continue;
                }
                if (label === 'Bytes up / down') {
                    var up = value.split('/')[0].trim();
                    var bytes = parseNiceBytes(up);
                    setText('bytes_in', bytes === null ? up : fmtBytes(bytes));
                }
                if (!mydata && label.indexOf('Connected') === 0) {
                    var segments = value.split('/');
                    if (segments.length > 1) {
                        setText('session_time_left', fmtTime(segments[segments.length - 1].trim()));
                    }
                }
            }

            if (!json) {
                var h1 = doc.querySelector('h1');
                var match = h1 && (h1.textContent || '').match(/Hi,\s*(.+?)!?\s*$/);
                if (match && match[1] && match[1].indexOf('trial') === -1) {
                    setText('username', match[1].trim());
                }
            }
        }

        /* د) احتياط أخير: الكارت المحفوظ في الجهاز */
        try {
            var saved = localStorage.getItem('AylaAutoCard');
            var usernameEl = document.getElementById('username');
            if (saved && usernameEl && !usernameEl.textContent.trim()) {
                usernameEl.textContent = saved;
            }
        } catch (e) {
            /* تجاهل */
        }
    }

    /* ---------- 5) اعتراض الاستعلام القديم الذي يفشل كل ثانية ---------- */
    var originalRequest = window.getRequest;
    if (typeof originalRequest === 'function') {
        window.getRequest = function (url) {
            if (typeof url === 'string' && url.indexOf('status?var=callBack') !== -1) {
                refresh(false);
                return;
            }
            return originalRequest.apply(this, arguments);
        };
    }

    refresh(true);
    setInterval(function () {
        if (panelVisible()) {
            refresh(false);
        }
    }, 3000);
})();
