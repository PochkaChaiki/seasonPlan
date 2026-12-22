import { categoryName } from '../tasks/workDisplay.js';

export default function RequiredWork({ items }) {
  return <section className="card stack">
    <h2>Обязательные работы</h2>
    {items === null ? <p>Требования ещё не загружены.</p> : items.length === 0 ? <p>Нет данных об обязательных работах.</p> : (
      <ul>{items.map((item, index) => <li key={`${item.category}-${item.taskId ?? index}`}>
        {`${categoryName(item.category)}: ${item.taskId ? item.complete ? 'задача выполнена' : 'задача не завершена' : 'задача отсутствует'}`}
      </li>)}</ul>
    )}
    <p>До ритуала подготовьте задачи и подтвердите назначения. Завершение работ учитывается после запуска сезона.</p>
  </section>;
}
