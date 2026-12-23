import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { App } from './App';
import { Controller } from './app/controller';
import { readEnv } from './lib/env';
import { followViewport } from './lib/viewport';
import './styles/app.css';

const controller = new Controller(readEnv(window));
void controller.init();
followViewport(window);

createRoot(document.getElementById('root') as HTMLElement).render(
  <StrictMode>
    <App controller={controller} />
  </StrictMode>,
);
