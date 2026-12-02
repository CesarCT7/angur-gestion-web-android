const lines = document.getElementById('quote-lines');
const totals = document.getElementById('quote-totals');
const ivaPercent = BigInt(totals.dataset.ivaPercent);
const money = new Intl.NumberFormat('es-MX', { style: 'currency', currency: 'MXN' });

function renumberLines() {
    [...lines.rows].forEach((row, index) => {
        row.querySelectorAll('[name]').forEach(field => {
            field.name = field.name.replace(/items\[\d+\]/, `items[${index}]`);
            field.id = field.name.replace(/[\[\].]/g, '_');
        });
    });
}

function updateTotals() {
    let subtotalCents = 0n;
    let taxCents = 0n;
    for (const row of lines.rows) {
        const price = row.querySelector('.product-select').selectedOptions[0]?.dataset.price;
        const quantity = row.querySelector('input[type="number"]');
        row.querySelector('.price-cell').textContent = price ? money.format(Number(price)) : '—';
        if (!price || !quantity.value || !quantity.validity.valid) continue;

        const [whole, fraction = ''] = price.split('.');
        const priceCents = BigInt(whole) * 100n + BigInt(fraction.padEnd(2, '0'));
        const lineCents = priceCents * BigInt(quantity.valueAsNumber);
        subtotalCents += lineCents;
        taxCents += (lineCents * ivaPercent + 50n) / 100n;
    }
    document.getElementById('quote-subtotal').textContent = money.format(Number(subtotalCents) / 100);
    document.getElementById('quote-tax').textContent = money.format(Number(taxCents) / 100);
    document.getElementById('quote-total').textContent = money.format(Number(subtotalCents + taxCents) / 100);
}

document.getElementById('add-line').addEventListener('click', () => {
    const row = lines.rows[0].cloneNode(true);
    row.querySelectorAll('select,input').forEach(field => { field.value = ''; });
    lines.append(row);
    renumberLines();
    updateTotals();
    row.querySelector('select').focus();
});

lines.addEventListener('click', event => {
    if (event.target.matches('.remove-line') && lines.rows.length > 1) {
        event.target.closest('tr').remove();
        renumberLines();
        updateTotals();
    }
});
lines.addEventListener('change', updateTotals);
lines.addEventListener('input', updateTotals);
updateTotals();
