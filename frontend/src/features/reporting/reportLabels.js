export const blockerLabels = {
  'ritual-success': 'Завершите ритуал успешно.',
  'completed-tasks': 'Не все обязательные задачи завершены.',
  'completed-corrections': 'Завершите корректирующие действия.',
  'critical-incidents': 'Закройте открытые критические инциденты.',
  'climate-metrics': 'Добавьте недостающие итоговые измерения.',
  'pollen-totals': 'Нет итоговых данных по пыльце.'
};

export const blockerLabel = (code) => Object.hasOwn(blockerLabels, code)
  ? blockerLabels[code] : 'Обновите отчёт и проверьте итоги сезона.';

export const reportStatusLabel = (status) => status === 'APPROVED' ? 'Утверждён' : 'Черновик';
