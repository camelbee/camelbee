import { create } from 'zustand';

/** Who is speaking, so that the voice, the microphone and the tutorial wait for each other. */
interface SpeechState {
  readingAnswer: boolean;
  readingTutorial: boolean;
  /** The user is typing or saying something in the chat. */
  writing: boolean;
}

export const useSpeechStore = create<SpeechState>()(() => ({
  readingAnswer: false,
  readingTutorial: false,
  writing: false,
}));
