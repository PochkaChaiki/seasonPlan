import { useEffect, useState } from 'react';
import { apiRequest } from '../../api/lifecycleApi.js';

export function useRead(path, refresh = 0) {
  const [result, setResult] = useState(null);
  useEffect(() => {
    if (!path) return undefined;
    let active = true;
    apiRequest(path).then(
      (data) => { if (active) setResult({ path, refresh, data }); },
      (error) => { if (active) setResult({ path, refresh, error }); }
    );
    return () => { active = false; };
  }, [path, refresh]);
  if (!path) return {};
  return result?.path === path && result.refresh === refresh ? result : { loading: true };
}
