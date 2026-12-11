import { useEffect, useState } from 'react';
import { listSkills } from '../api/skills';
import { getErrorMessage } from '../lib/errors';
import type { Skill } from '../types';

export function useSkills() {
  const [skills, setSkills] = useState<Skill[]>([]);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    listSkills()
      .then((result) => {
        setSkills(result);
        setError(null);
      })
      .catch((err) => setError(getErrorMessage(err, 'Could not load skills.')));
  }, []);

  return { skills, error };
}
