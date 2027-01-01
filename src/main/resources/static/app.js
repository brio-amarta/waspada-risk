'use strict';
const $ = selector => document.querySelector(selector);
const currency = n => 'Rp' + n.toLocaleString('id-ID');
const labels = {POSTED:'Berhasil', REVIEW:'Perlu tinjauan', PENDING:'Menunggu', BLOCKED:'Diblokir',
    INSUFFICIENT:'Saldo kurang', ALLOW:'Diizinkan', BLOCK:'Diblokir'};
let historyRows = [];

function element(tag, text, css) {
    const node = document.createElement(tag);
    if (text != null) node.textContent = text;
    if (css) node.className = css;
    return node;
}

async function api(path, body, key) {
    const headers = {'Content-Type':'application/json'};
    if (key) headers['Idempotency-Key'] = key;
    const response = await fetch('/api/' + path, body ? {method:'POST', headers, body:JSON.stringify(body)} : {});
    const data = await response.json().catch(() => ({}));
    if (!response.ok) throw new Error(data.detail || 'Permintaan gagal (' + response.status + ')');
    return data;
}

function card(label, caption, amount) {
    const node = element('article');
    node.append(element('b',label), element('small',caption), element('div',amount,'amount'));
    $('#cards').append(node);
}

function fact(name, value) {
    const line = element('div',null,'line');
    line.append(element('small',name),element('span',value));
    $('#facts').append(line);
}

function render(rows) {
    $('#rows').replaceChildren();
    $('#empty').hidden = rows.length > 0;
    $('#empty').textContent = $('#filter').value ? 'Tidak ada data untuk status ini.' : emptyMessage;
    for (const row of rows) {
        const tr = element('tr');
        const date = new Date(row.createdAt);
        const time = element('td');
        time.append(element('b', date.toLocaleTimeString('id-ID')),element('time',date.toLocaleDateString('id-ID',{day:'numeric',month:'short',year:'numeric'})));
        const status = row.status || row.decision;
        const badge = element('td');
        badge.append(element('span',labels[status],'tag '+status));
        const action = element('td');
        const button = element('button',actionLabel(status),'link');
        button.onclick = () => openDetail(row).catch(report);
        action.append(button);
        const id = element('td', (row.fromAccount || row.sender)+' → '+ (row.toAccount || row.recipient));
        const amount = element('td');
        amount.append(element('b',currency(row.amount)));
        tr.append(time,id,amount);
        if (row.reason) tr.append(element('td',reasons[row.reason]));
        tr.append(badge,action);
        $('#rows').append(tr);
    }
}

function report(error) {
    const target = $('dialog[open] .error') || $('#message');
    target.textContent = error.message;
}

async function execute(btn, fn) {
    btn.disabled = true;
    try {
        await fn();
    } catch (error) {
        report(error);
    } finally {
        btn.disabled = false;
    }
}

function openFacts(row) {
    $('#facts').replaceChildren();
    $('#next').replaceChildren();
    $('#detail .error').textContent = '';
    fact('ID',row.id);
    fact('Nominal',currency(row.amount));
    fact('Status',labels[row.status || row.decision]);
    $('#detail').showModal();
}

async function finish(row) {
    $('dialog[open]')?.close();
    $('#filter').value = '';
    $('#message').textContent = currency(row.amount)+' · '+labels[row.status || row.decision]+hint(row);
    await load();
}

function start() {
    document.querySelectorAll('.close').forEach(b => b.onclick = () => b.closest('dialog').close());
    $('#new').onclick = () => {
        $('#create .error').textContent = '';
        $('#create').showModal();
    };
    $('#reload').onclick = () => {
        $('#message').textContent = '';
        load().catch(report);
    };
    $('#filter').onchange = () => filter().catch(report);
    $('#payment').onsubmit = e => {
        e.preventDefault();
        const payload = {fromAccount:$('#from').value,toAccount:$('#to').value,amount:Number($('#amount').value)};
        if (payload.fromAccount === payload.toAccount) return report(new Error('Pilih rekening tujuan yang berbeda.'));
        execute(e.submitter, async () => {
            // Preserve the request ID if the browser loses the response.
            const fingerprint = JSON.stringify(payload);
            const key = sessionStorage.getItem(fingerprint) || crypto.randomUUID();
            sessionStorage.setItem(fingerprint,key);
            const result = await submit(key,payload);
            if (result.status !== 'PENDING') sessionStorage.removeItem(fingerprint);
            await finish(result);
        });
    };
    load().catch(report);
}

const emptyMessage = 'Belum ada pemeriksaan. Pilih “Simulasi risiko” atau kirim transfer dari Arus.';
const reasons = {AMOUNT_LIMIT:'Batas nominal',VELOCITY_LIMIT:'Batas frekuensi',HIGH_AMOUNT:'Nominal tinggi',
    RAPID_ATTEMPTS:'Percobaan beruntun',NORMAL:'Dalam batas'};
const actionLabel = status => status === 'REVIEW' ? 'Tinjau' : 'Detail';
const hint = row => ' · '+reasons[row.reason];
const submit = (key,payment) => api('checks/'+key,payment);

async function load() {
    historyRows = await api('checks');
    $('#cards').replaceChildren();
    for (const value of ['REVIEW','ALLOW','BLOCK']) {
        card(labels[value],'Dari '+historyRows.length+' pemeriksaan terakhir',historyRows.filter(r => r.decision === value).length);
    }
    await filter();
}
async function filter() {
    const value = $('#filter').value;
    render(value === 'REVIEW' ? await api('checks?queue=true') : historyRows.filter(c => !value || c.decision === value));
}
async function openDetail(row) {
    const c = await api('checks/'+row.id);
    openFacts(c);
    fact('Rute',c.sender+' → '+c.recipient);
    fact('Alasan awal',reasons[c.reason]);
    fact('Frekuensi',c.attempts+' kali dalam 60 detik');
    if (c.analyst) {
        fact('Analis',c.analyst);
        fact('Waktu',new Date(c.reviewedAt).toLocaleString('id-ID'));
        fact('Catatan',c.note);
    }
    if (c.decision !== 'REVIEW') return;
    const form = element('form');
    const label = element('label','Catatan tinjauan');
    const note = element('textarea');
    note.required = true;
    note.maxLength = 240;
    label.append(note);
    const actions = element('div',null,'row');
    for (const outcome of ['BLOCK','ALLOW']) {
        const button = element('button',outcome === 'BLOCK' ? 'Blokir' : 'Izinkan',outcome === 'ALLOW' ? 'primary' : '');
        button.value = outcome;
        actions.append(button);
    }
    form.append(label,actions);
    form.onsubmit = e => {
        e.preventDefault();
        if (!note.value.trim()) return report(new Error('Isi catatan tinjauan.'));
        execute(e.submitter, async () => {
            const result = await api('checks/'+row.id+'/review',{outcome:e.submitter.value,note:note.value});
            await finish(result);
        });
    };
    $('#next').append(form);
}
start();
