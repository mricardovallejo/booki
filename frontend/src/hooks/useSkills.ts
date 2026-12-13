import { useCallback, useEffect, useState } from 'react';
import { listSkills } from '../api/skills';
import { getErrorMessage } from '../lib/errors';
import type { Skill } from '../types';

/** Core skills plus the user's own. `reload` after creating, editing or deleting one. */
export function useSkills() {
  const [skills, setSkills] = useState<Skill[]>([]);
  const [error, setError] = useState<string | null>(null);

  const reload = useCallback(
    () =>
      listSkills()
        .then((result) => {
          setSkills(result);
          setError(null);
        })
        .catch((err) => setError(getErrorMessage(err, 'Could not load skills.'))),
    []
  );

  useEffect(() => {
    reload();
  }, [reload]);

  return { skills, error, reload };
}
