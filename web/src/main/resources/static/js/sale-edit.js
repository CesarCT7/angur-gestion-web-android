const lines = document.getElementById('sale-edit-lines');
const rowTemplate = document.getElementById('sale-edit-row');

function renumberLines() {
    [...lines.rows].forEach((row, index) => {
        row.querySelector('select').name = `items[${index}].productId`;
        row.querySelector('input').name = `items[${index}].quantity`;
    });
}

document.getElementById('sale-edit-add')?.addEventListener('click', () => {
    lines.append(rowTemplate.content.cloneNode(true));
    renumberLines();
    lines.rows[lines.rows.length - 1].querySelector('select').focus();
});

lines.addEventListener('click', event => {
    if (event.target.matches('.remove-line')) {
        event.target.closest('tr').remove();
        renumberLines();
    }
});
