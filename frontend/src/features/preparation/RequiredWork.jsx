export default function RequiredWork({ items }) {
  return (
    <section className="card stack">
      <h4>Обязательные работы</h4>
      {items === null ? <p>Требования ещё не загружены.</p> : items.length === 0 ? <p>Сервер не вернул обязательные работы.</p> : (
        <ul>{items.map((item, index) => <li key={`${item.category}-${item.taskId ?? index}`}>
          {item.category}: {item.taskId ? `${item.taskId} — ${item.complete ? 'выполнена' : 'не завершена'}` : 'задача отсутствует'}
        </li>)}</ul>
      )}
      <p className="note">Завершение работ требуется в ACTIVE, а не для готовности к ритуалу. Готовность рассчитывает сервер.</p>
    </section>
  );
}
